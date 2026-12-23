package com.iotabuild.campuscircle.voice.participant.application

import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.voice.common.exception.VoiceHostCannotRaiseHandException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidStateException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantBannedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantNotFoundException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomEndedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomFullException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotActiveException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotFoundException
import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.StageStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import com.iotabuild.campuscircle.voice.common.validation.VoiceValidation
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.livekit.configuration.LiveKitProperties
import com.iotabuild.campuscircle.voice.livekit.configuration.VoiceProperties
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomBanRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.participant.domain.VoiceRoomParticipantEntity
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.dto.JoinVoiceRoomResponse
import com.iotabuild.campuscircle.voice.room.dto.VoiceParticipantResponse
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

@Service
class VoiceParticipantService(
    private val roomRepository: VoiceRoomRepository,
    private val participantRepository: VoiceRoomParticipantRepository,
    private val banRepository: VoiceRoomBanRepository,
    private val eventRepository: VoiceRoomEventRepository,
    private val userRepository: UserRepository,
    private val liveKitGateway: LiveKitGateway,
    private val voiceProperties: VoiceProperties,
    private val liveKitProperties: LiveKitProperties,
    private val transactionTemplate: TransactionTemplate
) {
    private val logger = LoggerFactory.getLogger(VoiceParticipantService::class.java)
    private val reactionTimestamps = ConcurrentHashMap<String, Instant>()

    private data class SlotReservationResult(
        val participantId: UUID,
        val livekitRoomName: String,
        val identity: String,
        val role: ParticipantRole,
        val stageStatus: StageStatus,
        val displayName: String,
        val newlyReserved: Boolean
    )

    fun joinRoom(actorId: String, roomId: UUID): JoinVoiceRoomResponse {
        val reservation = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.isDeleted) {
                throw VoiceRoomNotFoundException(roomId)
            }
            if (room.status.isTerminal() || room.status == RoomStatus.ENDING) {
                throw VoiceRoomEndedException(roomId)
            }
            if (room.status != RoomStatus.ACTIVE) {
                throw VoiceInvalidStateException("Voice room is not active")
            }
            if (banRepository.isUserBanned(roomId, actorId, now)) {
                throw VoiceParticipantBannedException(roomId, actorId)
            }

            val user = userRepository.findById(actorId)
                .orElseThrow { UserNotFoundException("User not found: $actorId") }

            val existing = participantRepository.findActiveByRoomIdAndUserId(roomId, actorId)
            if (existing != null) {
                if (existing.status == ParticipantStatus.JOINING) {
                    existing.reservationExpiresAt = now.plusSeconds(voiceProperties.room.reservationTimeoutSeconds)
                }
                if (existing.role == ParticipantRole.HOST) {
                    existing.stageStatus = StageStatus.ON_STAGE
                }
                existing.transportStatus = TransportStatus.CONNECTING
                existing.updatedAt = now
                participantRepository.save(existing)

                if (actorId == room.createdBy && room.hostDisconnectedAt != null) {
                    room.hostDisconnectedAt = null
                    room.updatedAt = now
                    roomRepository.save(room)
                }
                return@execute SlotReservationResult(
                    participantId = existing.id!!,
                    livekitRoomName = room.livekitRoomName,
                    identity = existing.livekitIdentity,
                    role = existing.role,
                    stageStatus = existing.stageStatus,
                    displayName = user.name.ifBlank { "User" },
                    newlyReserved = false
                )
            }

            val occupied = participantRepository.countOccupiedSlots(roomId, now)
            if (occupied >= room.capacity) {
                throw VoiceRoomFullException(roomId, room.capacity)
            }

            val isHost = actorId == room.createdBy
            val role = if (isHost) ParticipantRole.HOST else ParticipantRole.PARTICIPANT
            val initialStage = if (isHost) StageStatus.ON_STAGE else StageStatus.WAITING

            val saved = participantRepository.save(
                VoiceRoomParticipantEntity(
                    roomId = roomId,
                    userId = actorId,
                    role = role,
                    status = ParticipantStatus.JOINING,
                    stageStatus = initialStage,
                    transportStatus = TransportStatus.CONNECTING,
                    isMuted = !isHost,
                    handRaised = false,
                    livekitIdentity = actorId,
                    reservationExpiresAt = now.plusSeconds(voiceProperties.room.reservationTimeoutSeconds),
                    createdAt = now,
                    updatedAt = now
                )
            )
            if (isHost && room.hostDisconnectedAt != null) {
                room.hostDisconnectedAt = null
                room.updatedAt = now
                roomRepository.save(room)
            }
            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = actorId,
                    eventType = VoiceEventType.PARTICIPANT_JOINING,
                    metadata = mapOf("stageStatus" to initialStage.name)
                )
            )
            SlotReservationResult(
                participantId = saved.id!!,
                livekitRoomName = room.livekitRoomName,
                identity = saved.livekitIdentity,
                role = role,
                stageStatus = initialStage,
                displayName = user.name.ifBlank { "User" },
                newlyReserved = true
            )
        } ?: error("Failed to reserve voice room slot")

        val ttlSeconds = voiceProperties.room.tokenTtlSeconds
        val canPublishAndSubscribe = reservation.stageStatus == StageStatus.ON_STAGE
        val token = try {
            liveKitGateway.generateParticipantToken(
                roomName = reservation.livekitRoomName,
                identity = reservation.identity,
                displayName = reservation.displayName,
                ttlSeconds = ttlSeconds,
                canPublishAndSubscribe = canPublishAndSubscribe
            )
        } catch (ex: Exception) {
            if (reservation.newlyReserved) {
                releaseFailedReservation(reservation.participantId)
            }
            throw ex
        }

        logger.info(
            "Issued voice token: roomId={}, userId={}, role={}, stage={}",
            roomId, actorId, reservation.role, reservation.stageStatus
        )

        if (reservation.stageStatus == StageStatus.WAITING) {
            liveKitGateway.sendRoomData(
                reservation.livekitRoomName,
                """{"type":"ROOM_PARTICIPANT_WAITING","roomId":"$roomId","userId":"$actorId","stageStatus":"WAITING"}"""
            )
        }

        return JoinVoiceRoomResponse(
            roomId = roomId,
            livekitUrl = liveKitProperties.clientWebSocketUrl(),
            livekitRoomName = reservation.livekitRoomName,
            token = token,
            identity = reservation.identity,
            role = reservation.role,
            stageStatus = reservation.stageStatus,
            expiresAt = Instant.now().plusSeconds(ttlSeconds)
        )
    }

    fun leaveRoom(actorId: String, roomId: UUID) {
        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, actorId)
            if (participant != null) {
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
                            actorId = actorId,
                            eventType = VoiceEventType.HOST_DISCONNECTED
                        )
                    )
                } else {
                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = actorId,
                            eventType = VoiceEventType.PARTICIPANT_LEFT
                        )
                    )
                }
            }
            room.livekitRoomName
        }

        if (roomName != null) {
            liveKitGateway.sendRoomData(
                roomName,
                """{"type":"ROOM_PARTICIPANT_LEFT","roomId":"$roomId","userId":"$actorId"}"""
            )
            runCatching { liveKitGateway.removeParticipant(roomName, actorId) }
        }
    }

    fun setHandRaised(actorId: String, roomId: UUID, raised: Boolean) {
        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.status != RoomStatus.ACTIVE) {
                throw VoiceRoomNotActiveException(roomId)
            }
            if (room.createdBy == actorId) {
                throw VoiceHostCannotRaiseHandException()
            }
            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, actorId)
                ?: throw VoiceParticipantNotFoundException(roomId, actorId)
            if (participant.role == ParticipantRole.HOST) {
                throw VoiceHostCannotRaiseHandException()
            }

            if (participant.handRaised == raised) {
                return@execute null
            }
            participant.handRaised = raised
            participant.handRaisedAt = if (raised) now else null
            participant.updatedAt = now
            participantRepository.save(participant)

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = actorId,
                    eventType = if (raised) VoiceEventType.HAND_RAISED else VoiceEventType.HAND_LOWERED
                )
            )
            room.livekitRoomName
        }

        if (roomName != null) {
            val eventType = if (raised) "PARTICIPANT_HAND_RAISED" else "PARTICIPANT_HAND_LOWERED"
            liveKitGateway.sendRoomData(
                roomName,
                """{"type":"$eventType","roomId":"$roomId","userId":"$actorId","handRaised":$raised}"""
            )
        }
    }

    fun sendReaction(actorId: String, roomId: UUID, rawEmoji: String) {
        val emoji = rawEmoji.trim()
        if (emoji !in VoiceValidation.ALLOWED_REACTIONS) {
            throw VoiceInvalidStateException("Unsupported emoji reaction")
        }

        val now = Instant.now()
        val rateKey = "$roomId:$actorId"
        val previous = reactionTimestamps[rateKey]
        if (previous != null && previous.plusMillis(1000).isAfter(now)) {
            throw VoiceInvalidStateException("Reaction rate limit exceeded; please slow down")
        }
        reactionTimestamps[rateKey] = now

        val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
        if (room.status.isTerminal() || room.status == RoomStatus.ENDING) {
            throw VoiceRoomEndedException(roomId)
        }
        participantRepository.findActiveByRoomIdAndUserId(roomId, actorId)
            ?: throw VoiceParticipantNotFoundException(roomId, actorId)

        // Ephemeral reaction: broadcast via LiveKit data channel, never persisted in PostgreSQL
        liveKitGateway.sendRoomData(
            room.livekitRoomName,
            """{"type":"REACTION","userId":"$actorId","emoji":"$emoji"}"""
        )
    }

    fun listParticipants(actorId: String, roomId: UUID, pageable: Pageable): Page<VoiceParticipantResponse> {
        val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
        val page = participantRepository.findByRoomIdAndStatusIn(
            room.id!!,
            listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED),
            pageable
        )
        val userIds = page.content.map { it.userId }.distinct()
        val usersById = userRepository.findAllById(userIds).associateBy { it.uid }

        return page.map { participant ->
            val user = usersById[participant.userId]
            VoiceParticipantResponse(
                userId = participant.userId,
                name = user?.name?.ifBlank { "User" } ?: "User",
                image = user?.image,
                isVerified = user?.isVerified ?: false,
                role = participant.role,
                status = participant.status,
                stageStatus = if (participant.role == ParticipantRole.HOST) StageStatus.ON_STAGE else participant.stageStatus,
                transportStatus = participant.transportStatus,
                isMuted = participant.isMuted,
                handRaised = participant.handRaised,
                joinedAt = participant.joinedAt
            )
        }
    }

    fun refreshToken(actorId: String, roomId: UUID): JoinVoiceRoomResponse {
        val details = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.status.isTerminal() || room.status == RoomStatus.ENDING) {
                throw VoiceRoomEndedException(roomId)
            }
            if (banRepository.isUserBanned(roomId, actorId, now)) {
                throw VoiceParticipantBannedException(roomId, actorId)
            }
            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, actorId)
                ?: throw VoiceParticipantNotFoundException(roomId, actorId)
            val user = userRepository.findById(actorId)
                .orElseThrow { UserNotFoundException("User not found: $actorId") }

            Triple(room.livekitRoomName, participant, user.name.ifBlank { "User" })
        } ?: error("Failed to refresh voice token")

        val (roomName, participant, displayName) = details
        val ttlSeconds = voiceProperties.room.tokenTtlSeconds
        val token = liveKitGateway.generateParticipantToken(
            roomName = roomName,
            identity = participant.livekitIdentity,
            displayName = displayName,
            ttlSeconds = ttlSeconds,
            canPublishAndSubscribe = participant.stageStatus == StageStatus.ON_STAGE
        )

        return JoinVoiceRoomResponse(
            roomId = roomId,
            livekitUrl = liveKitProperties.clientWebSocketUrl(),
            livekitRoomName = roomName,
            token = token,
            identity = participant.livekitIdentity,
            role = participant.role,
            stageStatus = participant.stageStatus,
            expiresAt = Instant.now().plusSeconds(ttlSeconds)
        )
    }

    private fun releaseFailedReservation(participantId: UUID) {
        transactionTemplate.executeWithoutResult {
            val entity = participantRepository.findById(participantId).orElse(null) ?: return@executeWithoutResult
            if (entity.status == ParticipantStatus.JOINING) {
                val now = Instant.now()
                entity.status = ParticipantStatus.FAILED
                entity.transportStatus = TransportStatus.DISCONNECTED
                entity.leftAt = now
                entity.updatedAt = now
                participantRepository.save(entity)
            }
        }
    }
}
