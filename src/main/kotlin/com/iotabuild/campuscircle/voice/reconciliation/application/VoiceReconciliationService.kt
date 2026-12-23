package com.iotabuild.campuscircle.voice.reconciliation.application

import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.livekit.configuration.LiveKitProperties
import com.iotabuild.campuscircle.voice.livekit.configuration.VoiceProperties
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID

data class VoiceReconciliationResult(
    val expiredReservationsCleaned: Int,
    val staleCreatingRoomsFailed: Int,
    val hostGraceExpiredRoomsEnded: Int,
    val missingLiveKitRoomsEnded: Int,
    val staleParticipantsCleaned: Int
)

@Service
class VoiceReconciliationService(
    private val roomRepository: VoiceRoomRepository,
    private val participantRepository: VoiceRoomParticipantRepository,
    private val eventRepository: VoiceRoomEventRepository,
    private val liveKitGateway: LiveKitGateway,
    private val voiceProperties: VoiceProperties,
    private val liveKitProperties: LiveKitProperties,
    private val transactionTemplate: TransactionTemplate
) {
    private val logger = LoggerFactory.getLogger(VoiceReconciliationService::class.java)

    fun reconcile(now: Instant = Instant.now()): VoiceReconciliationResult {
        val expiredReservations = expireReservations(now)
        val staleCreating = failStaleCreatingRooms(now)
        val hostGraceEnded = endHostGraceExpiredRooms(now)
        val endingFinalized = finalizeEndingAndDeletedRooms(now)
        val (missingRoomsEnded, staleParticipants) = reconcileAgainstLiveKit(now)

        val result = VoiceReconciliationResult(
            expiredReservationsCleaned = expiredReservations,
            staleCreatingRoomsFailed = staleCreating,
            hostGraceExpiredRoomsEnded = hostGraceEnded + endingFinalized,
            missingLiveKitRoomsEnded = missingRoomsEnded,
            staleParticipantsCleaned = staleParticipants
        )
        logger.info("Voice reconciliation completed: {}", result)
        return result
    }

    private fun finalizeEndingAndDeletedRooms(now: Instant): Int {
        val endingRooms = roomRepository.findByStatusIn(listOf(RoomStatus.ENDING))
        val deletedActive = roomRepository.findByIsDeletedTrueAndStatusIn(listOf(RoomStatus.CREATING, RoomStatus.ACTIVE))
        val candidates = (endingRooms + deletedActive).distinctBy { it.id }
        var finalized = 0

        for (candidate in candidates) {
            val roomId = candidate.id ?: continue
            val closed = runCatching {
                liveKitGateway.deleteRoom(candidate.livekitRoomName)
            }.isSuccess
            if (!closed) continue

            val updated = transactionTemplate.execute {
                val room = roomRepository.findByIdForUpdate(roomId) ?: return@execute false
                if (room.status.isTerminal()) return@execute false
                room.status = RoomStatus.ENDED
                room.endedAt = room.endedAt ?: now
                room.updatedAt = now
                roomRepository.save(room)

                val active = participantRepository.findAllByRoomIdAndStatusIn(
                    roomId,
                    listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
                )
                active.forEach {
                    it.status = ParticipantStatus.LEFT
                    it.transportStatus = TransportStatus.DISCONNECTED
                    it.leftAt = now
                    it.updatedAt = now
                }
                participantRepository.saveAll(active)
                true
            } ?: false
            if (updated) finalized++
        }
        return finalized
    }

    private fun expireReservations(now: Instant): Int {
        return transactionTemplate.execute {
            val expired = participantRepository.findExpiredReservations(now)
            if (expired.isEmpty()) return@execute 0

            expired.forEach { participant ->
                participant.status = ParticipantStatus.FAILED
                participant.leftAt = now
                participant.updatedAt = now
                eventRepository.save(
                    VoiceRoomEventEntity(
                        roomId = participant.roomId,
                        actorId = participant.userId,
                        eventType = VoiceEventType.RESERVATION_EXPIRED
                    )
                )
            }
            participantRepository.saveAll(expired)
            expired.size
        } ?: 0
    }

    private fun failStaleCreatingRooms(now: Instant): Int {
        val cutoff = now.minusSeconds(voiceProperties.room.reservationTimeoutSeconds)
        return transactionTemplate.execute {
            val stale = roomRepository.findByStatusAndCreatedAtBefore(RoomStatus.CREATING, cutoff)
            if (stale.isEmpty()) return@execute 0
            stale.forEach { room ->
                room.status = RoomStatus.FAILED
                room.endedAt = now
                room.updatedAt = now
                eventRepository.save(
                    VoiceRoomEventEntity(
                        roomId = room.id!!,
                        actorId = room.createdBy,
                        eventType = VoiceEventType.ROOM_FAILED,
                        metadata = mapOf("reason" to "creating_timeout")
                    )
                )
            }
            roomRepository.saveAll(stale)
            stale.size
        } ?: 0
    }

    private fun endHostGraceExpiredRooms(now: Instant): Int {
        val cutoff = now.minusSeconds(voiceProperties.room.hostGracePeriodSeconds)
        val candidates = roomRepository.findActiveRoomsWithExpiredHostGrace(cutoff)
        var endedCount = 0

        for (candidate in candidates) {
            val roomId = candidate.id ?: continue
            val livekitRoomName = transactionTemplate.execute {
                val room = roomRepository.findByIdForUpdate(roomId) ?: return@execute null
                if (room.status != RoomStatus.ACTIVE || room.hostDisconnectedAt == null) return@execute null
                if (room.hostDisconnectedAt!!.isAfter(cutoff)) return@execute null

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
                    it.leftAt = now
                    it.updatedAt = now
                }
                participantRepository.saveAll(active)
                eventRepository.save(
                    VoiceRoomEventEntity(
                        roomId = roomId,
                        actorId = room.createdBy,
                        eventType = VoiceEventType.ROOM_ENDED,
                        metadata = mapOf("reason" to "host_grace_expired")
                    )
                )
                room.livekitRoomName
            }

            if (livekitRoomName != null) {
                endedCount++
                runCatching { liveKitGateway.deleteRoom(livekitRoomName) }
            }
        }
        return endedCount
    }

    private fun reconcileAgainstLiveKit(now: Instant): Pair<Int, Int> {
        if (!liveKitProperties.isConfigured()) {
            return 0 to 0
        }

        val activeRooms = roomRepository.findByStatus(RoomStatus.ACTIVE)
        var missingRoomsEnded = 0
        var staleParticipantsCleaned = 0

        for (room in activeRooms) {
            val roomId = room.id ?: continue
            val exists = runCatching { liveKitGateway.roomExists(room.livekitRoomName) }.getOrNull() ?: continue

            if (!exists) {
                val ended = endMissingRoom(roomId, now)
                if (ended) missingRoomsEnded++
                continue
            }

            val lkIdentities = runCatching {
                liveKitGateway.listParticipants(room.livekitRoomName).map { it.identity }.toSet()
            }.getOrNull() ?: continue

            staleParticipantsCleaned += cleanStaleConnectedParticipants(roomId, lkIdentities, now)
        }

        return missingRoomsEnded to staleParticipantsCleaned
    }

    private fun endMissingRoom(roomId: UUID, now: Instant): Boolean {
        return transactionTemplate.execute {
            val room = roomRepository.findByIdForUpdate(roomId) ?: return@execute false
            if (room.status != RoomStatus.ACTIVE) return@execute false
            // Avoid ending a brand-new room before its first participant joins if LiveKit hasn't created it yet
            if (room.createdAt.isAfter(now.minusSeconds(voiceProperties.room.reservationTimeoutSeconds))) {
                return@execute false
            }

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
                it.leftAt = now
                it.updatedAt = now
            }
            participantRepository.saveAll(active)
            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    eventType = VoiceEventType.ROOM_ENDED,
                    metadata = mapOf("reason" to "livekit_room_missing")
                )
            )
            true
        } ?: false
    }

    private fun cleanStaleConnectedParticipants(
        roomId: UUID,
        livekitIdentities: Set<String>,
        now: Instant
    ): Int {
        return transactionTemplate.execute {
            val connected = participantRepository.findAllByRoomIdAndStatusIn(
                roomId,
                listOf(ParticipantStatus.CONNECTED)
            )
            val stale = connected.filter { it.livekitIdentity !in livekitIdentities }
            if (stale.isEmpty()) return@execute 0

            stale.forEach {
                it.status = ParticipantStatus.LEFT
                it.leftAt = now
                it.updatedAt = now
                eventRepository.save(
                    VoiceRoomEventEntity(
                        roomId = roomId,
                        actorId = it.userId,
                        eventType = VoiceEventType.PARTICIPANT_LEFT,
                        metadata = mapOf("reason" to "reconciliation_missing_in_livekit")
                    )
                )
            }
            participantRepository.saveAll(stale)
            stale.size
        } ?: 0
    }
}
