package com.iotabuild.campuscircle.voice.webhook.application

import com.iotabuild.campuscircle.voice.common.exception.LiveKitUnavailableException
import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import com.iotabuild.campuscircle.voice.livekit.configuration.LiveKitProperties
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import com.iotabuild.campuscircle.voice.webhook.domain.ProcessedLiveKitWebhookEntity
import com.iotabuild.campuscircle.voice.webhook.infrastructure.ProcessedLiveKitWebhookRepository
import io.livekit.server.WebhookReceiver
import livekit.LivekitWebhook
import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant

class InvalidWebhookSignatureException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

@Service
class LiveKitWebhookService(
    private val liveKitProperties: LiveKitProperties,
    private val processedWebhookRepository: ProcessedLiveKitWebhookRepository,
    private val roomRepository: VoiceRoomRepository,
    private val participantRepository: VoiceRoomParticipantRepository,
    private val eventRepository: VoiceRoomEventRepository,
    private val transactionTemplate: TransactionTemplate
) {
    private val logger = LoggerFactory.getLogger(LiveKitWebhookService::class.java)

    fun processRawWebhook(rawBody: String, authHeader: String?): Boolean {
        if (authHeader.isNullOrBlank()) {
            throw InvalidWebhookSignatureException("Missing Authorization header on LiveKit webhook")
        }
        if (!liveKitProperties.isConfigured()) {
            throw LiveKitUnavailableException("LiveKit credentials are not configured")
        }

        val token = authHeader.removePrefix("Bearer ").trim()
        val event = try {
            val receiver = WebhookReceiver(liveKitProperties.apiKey, liveKitProperties.apiSecret)
            receiver.receive(rawBody, token)
        } catch (ex: Exception) {
            logger.warn("Rejected LiveKit webhook with invalid signature: {}", ex.message)
            throw InvalidWebhookSignatureException("Invalid LiveKit webhook signature", ex)
        }

        return processVerifiedEvent(event)
    }

    internal fun processVerifiedEvent(event: LivekitWebhook.WebhookEvent): Boolean {
        val eventId = event.id
        if (eventId.isNullOrBlank()) {
            logger.warn("Ignoring LiveKit webhook without event id: type={}", event.event)
            return false
        }

        return try {
            transactionTemplate.execute {
                if (processedWebhookRepository.existsById(eventId)) {
                    logger.debug("Duplicate LiveKit webhook ignored: eventId={}, type={}", eventId, event.event)
                    return@execute false
                }

                processedWebhookRepository.saveAndFlush(
                    ProcessedLiveKitWebhookEntity(
                        eventId = eventId,
                        eventType = event.event ?: "unknown",
                        processedAt = Instant.now()
                    )
                )

                handleEvent(event)
                true
            } ?: false
        } catch (ex: DataIntegrityViolationException) {
            logger.debug("Concurrent duplicate LiveKit webhook ignored: eventId={}", eventId)
            false
        }
    }

    private fun handleEvent(event: LivekitWebhook.WebhookEvent) {
        val roomName = if (event.hasRoom()) event.room.name else null
        if (roomName.isNullOrBlank()) return

        val room = roomRepository.findByLivekitRoomName(roomName) ?: return
        val roomId = room.id!!
        val now = Instant.now()

        when (event.event) {
            "room_started" -> {
                if (room.status == RoomStatus.CREATING) {
                    room.status = RoomStatus.ACTIVE
                    room.updatedAt = now
                    roomRepository.save(room)
                    eventRepository.save(
                        VoiceRoomEventEntity(roomId = roomId, eventType = VoiceEventType.ROOM_ACTIVATED)
                    )
                }
            }

            "room_finished" -> {
                if (!room.status.isTerminal()) {
                    room.status = RoomStatus.ENDED
                    room.endedAt = now
                    room.updatedAt = now
                    room.hostDisconnectedAt = null
                    roomRepository.save(room)

                    val active = participantRepository.findAllByRoomIdAndStatusIn(
                        roomId,
                        listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
                    )
                    active.forEach {
                        it.status = ParticipantStatus.LEFT
                        it.transportStatus = TransportStatus.DISCONNECTED
                        it.handRaised = false
                        it.leftAt = now
                        it.updatedAt = now
                    }
                    participantRepository.saveAll(active)
                    eventRepository.save(
                        VoiceRoomEventEntity(roomId = roomId, eventType = VoiceEventType.ROOM_ENDED)
                    )
                }
            }

            "participant_joined" -> {
                if (!event.hasParticipant() || room.status.isTerminal()) return
                val identity = event.participant.identity
                val participant = participantRepository.findByRoomIdAndLivekitIdentityAndStatusIn(
                    roomId,
                    identity,
                    listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
                ) ?: return

                if (participant.status == ParticipantStatus.JOINING ||
                    participant.transportStatus != TransportStatus.CONNECTED
                ) {
                    participant.status = ParticipantStatus.CONNECTED
                    participant.transportStatus = TransportStatus.CONNECTED
                    participant.joinedAt = participant.joinedAt ?: now
                    participant.reservationExpiresAt = null
                    participant.updatedAt = now
                    participantRepository.save(participant)

                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = participant.userId,
                            eventType = VoiceEventType.PARTICIPANT_CONNECTED
                        )
                    )
                }

                if (participant.role == ParticipantRole.HOST && room.hostDisconnectedAt != null) {
                    room.hostDisconnectedAt = null
                    room.updatedAt = now
                    roomRepository.save(room)
                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = participant.userId,
                            eventType = VoiceEventType.HOST_RECONNECTED
                        )
                    )
                }
            }

            "participant_left" -> {
                if (!event.hasParticipant() || room.status.isTerminal()) return
                val identity = event.participant.identity
                val participant = participantRepository.findByRoomIdAndLivekitIdentityAndStatusIn(
                    roomId,
                    identity,
                    listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
                ) ?: return

                participant.status = ParticipantStatus.LEFT
                participant.transportStatus = TransportStatus.DISCONNECTED
                participant.handRaised = false
                participant.leftAt = now
                participant.updatedAt = now
                participantRepository.save(participant)

                if (participant.role == ParticipantRole.HOST && room.status == RoomStatus.ACTIVE) {
                    room.hostDisconnectedAt = now
                    room.updatedAt = now
                    roomRepository.save(room)
                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = participant.userId,
                            eventType = VoiceEventType.HOST_DISCONNECTED
                        )
                    )
                } else {
                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = participant.userId,
                            eventType = VoiceEventType.PARTICIPANT_LEFT
                        )
                    )
                }
            }
        }
    }
}
