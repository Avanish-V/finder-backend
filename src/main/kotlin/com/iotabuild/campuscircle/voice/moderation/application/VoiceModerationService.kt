package com.iotabuild.campuscircle.voice.moderation.application

import com.iotabuild.campuscircle.voice.common.exception.VoiceHostPermissionRequiredException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidParticipantIdException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidStateException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantBannedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantNotFoundException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantNotWaitingException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomEndedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomFullException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotActiveException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotFoundException
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.StageStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomBanEntity
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomReportEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomBanRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomReportRepository
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.dto.BanParticipantRequest
import com.iotabuild.campuscircle.voice.room.dto.ReportParticipantRequest
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID

@Service
class VoiceModerationService(
    private val roomRepository: VoiceRoomRepository,
    private val participantRepository: VoiceRoomParticipantRepository,
    private val banRepository: VoiceRoomBanRepository,
    private val eventRepository: VoiceRoomEventRepository,
    private val reportRepository: VoiceRoomReportRepository,
    private val liveKitGateway: LiveKitGateway,
    private val transactionTemplate: TransactionTemplate
) {
    private val logger = LoggerFactory.getLogger(VoiceModerationService::class.java)

    fun approveToStage(hostId: String, roomId: UUID, targetUserId: String) {
        val normalizedTargetId = targetUserId.trim()
        if (normalizedTargetId.isEmpty()) {
            throw VoiceInvalidParticipantIdException("Participant ID must not be blank")
        }

        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.isDeleted) throw VoiceRoomNotFoundException(roomId)
            requireHostAndNonSelfTarget(room.createdBy, hostId, normalizedTargetId)
            if (room.status != RoomStatus.ACTIVE) throw VoiceRoomNotActiveException(roomId)

            if (banRepository.isUserBanned(roomId, normalizedTargetId, now)) {
                throw VoiceParticipantBannedException(roomId, normalizedTargetId)
            }

            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, normalizedTargetId)
                ?: throw VoiceParticipantNotFoundException(roomId, normalizedTargetId)

            if (participant.stageStatus != StageStatus.WAITING) {
                throw VoiceParticipantNotWaitingException(roomId, normalizedTargetId)
            }

            val occupied = participantRepository.countOccupiedSlots(roomId, now)
            if (occupied > room.capacity) {
                throw VoiceRoomFullException(roomId, room.capacity)
            }

            participant.stageStatus = StageStatus.ON_STAGE
            participant.handRaised = false
            participant.handRaisedAt = null
            participant.updatedAt = now
            participantRepository.save(participant)

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = hostId,
                    targetId = normalizedTargetId,
                    eventType = VoiceEventType.PARTICIPANT_APPROVED_TO_STAGE
                )
            )
            room.livekitRoomName
        } ?: error("Failed to approve participant")

        liveKitGateway.updateParticipantStagePermissions(roomName, normalizedTargetId, onStage = true)
        liveKitGateway.sendRoomData(
            roomName,
            """{"type":"ROOM_PARTICIPANT_APPROVED","roomId":"$roomId","userId":"$normalizedTargetId","stageStatus":"ON_STAGE"}"""
        )
        logger.info("Host {} approved {} to ON_STAGE in room {}", hostId, normalizedTargetId, roomId)
    }

    fun moveToWaiting(hostId: String, roomId: UUID, targetUserId: String) {
        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.isDeleted) throw VoiceRoomNotFoundException(roomId)
            requireHostAndNonSelfTarget(room.createdBy, hostId, targetUserId)
            if (room.status.isTerminal()) throw VoiceRoomEndedException(roomId)

            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, targetUserId)
                ?: throw VoiceParticipantNotFoundException(roomId, targetUserId)

            participant.stageStatus = StageStatus.WAITING
            participant.isMuted = true
            participant.handRaised = false
            participant.handRaisedAt = null
            participant.updatedAt = now
            participantRepository.save(participant)

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = hostId,
                    targetId = targetUserId,
                    eventType = VoiceEventType.PARTICIPANT_MOVED_TO_WAITING
                )
            )
            room.livekitRoomName
        } ?: error("Failed to move participant to waiting")

        // Server-side audio isolation: revoke BOTH publish & subscribe on LiveKit
        liveKitGateway.updateParticipantStagePermissions(roomName, targetUserId, onStage = false)
        runCatching { liveKitGateway.muteParticipantAudio(roomName, targetUserId, true) }
        liveKitGateway.sendRoomData(
            roomName,
            """{"type":"STAGE_CHANGED","userId":"$targetUserId","stageStatus":"WAITING"}"""
        )
        logger.info("Host {} moved {} to WAITING in room {}", hostId, targetUserId, roomId)
    }

    fun setParticipantMuted(hostId: String, roomId: UUID, targetUserId: String, muted: Boolean) {
        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            requireHostAndNonSelfTarget(room.createdBy, hostId, targetUserId)
            if (room.status.isTerminal()) throw VoiceRoomEndedException(roomId)

            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, targetUserId)
                ?: throw VoiceParticipantNotFoundException(roomId, targetUserId)
            participant.isMuted = muted
            participant.updatedAt = now
            participantRepository.save(participant)

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = hostId,
                    targetId = targetUserId,
                    eventType = if (muted) VoiceEventType.PARTICIPANT_MUTED else VoiceEventType.PARTICIPANT_UNMUTED
                )
            )
            room.livekitRoomName
        } ?: error("Failed to authorize mute operation")

        liveKitGateway.muteParticipantAudio(roomName, targetUserId, muted)
        liveKitGateway.sendRoomData(
            roomName,
            """{"type":"MUTE_CHANGED","userId":"$targetUserId","isMuted":$muted}"""
        )
        logger.info("Host {} {} participant {} in room {}", hostId, if (muted) "muted" else "unmuted", targetUserId, roomId)
    }

    fun kickParticipant(hostId: String, roomId: UUID, targetUserId: String) {
        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.isDeleted) throw VoiceRoomNotFoundException(roomId)
            requireHostAndNonSelfTarget(room.createdBy, hostId, targetUserId)
            if (room.status.isTerminal()) throw VoiceRoomEndedException(roomId)

            val participant = participantRepository.findActiveByRoomIdAndUserId(roomId, targetUserId)
                ?: throw VoiceParticipantNotFoundException(roomId, targetUserId)

            participant.status = ParticipantStatus.KICKED
            participant.transportStatus = TransportStatus.DISCONNECTED
            participant.leftAt = now
            participant.updatedAt = now
            participantRepository.save(participant)

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = hostId,
                    targetId = targetUserId,
                    eventType = VoiceEventType.PARTICIPANT_KICKED
                )
            )
            room.livekitRoomName
        } ?: error("Failed to kick participant")

        runCatching { liveKitGateway.removeParticipant(roomName, targetUserId) }
        logger.info("Host {} kicked participant {} from room {}", hostId, targetUserId, roomId)
    }

    fun banParticipant(hostId: String, roomId: UUID, targetUserId: String, request: BanParticipantRequest) {
        val roomName = transactionTemplate.execute {
            val now = Instant.now()
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.isDeleted) throw VoiceRoomNotFoundException(roomId)
            requireHostAndNonSelfTarget(room.createdBy, hostId, targetUserId)
            if (room.status.isTerminal()) throw VoiceRoomEndedException(roomId)

            val expiresAt = request.durationMinutes?.takeIf { it > 0 }?.let { now.plusSeconds(it * 60) }
            val existingBan = banRepository.findByRoomIdAndBannedUserId(roomId, targetUserId)
            if (existingBan != null) {
                existingBan.moderatorId = hostId
                existingBan.reason = request.reason?.trim()?.takeIf { it.isNotEmpty() }
                existingBan.expiresAt = expiresAt
                banRepository.save(existingBan)
            } else {
                banRepository.save(
                    VoiceRoomBanEntity(
                        roomId = roomId,
                        bannedUserId = targetUserId,
                        moderatorId = hostId,
                        reason = request.reason?.trim()?.takeIf { it.isNotEmpty() },
                        expiresAt = expiresAt,
                        createdAt = now
                    )
                )
            }

            participantRepository.findActiveByRoomIdAndUserId(roomId, targetUserId)?.let { participant ->
                participant.status = ParticipantStatus.BANNED
                participant.transportStatus = TransportStatus.DISCONNECTED
                participant.leftAt = now
                participant.updatedAt = now
                participantRepository.save(participant)
            }

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = hostId,
                    targetId = targetUserId,
                    eventType = VoiceEventType.PARTICIPANT_BANNED,
                    metadata = mapOf("reason" to request.reason, "expiresAt" to expiresAt?.toString())
                )
            )
            room.livekitRoomName
        } ?: error("Failed to ban participant")

        runCatching { liveKitGateway.removeParticipant(roomName, targetUserId) }
        logger.info("Host {} banned participant {} from room {}", hostId, targetUserId, roomId)
    }

    fun unbanParticipant(hostId: String, roomId: UUID, targetUserId: String) {
        transactionTemplate.executeWithoutResult {
            val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.createdBy != hostId) {
                throw VoiceHostPermissionRequiredException()
            }
            val deleted = banRepository.deleteByRoomIdAndBannedUserId(roomId, targetUserId)
            if (deleted > 0) {
                eventRepository.save(
                    VoiceRoomEventEntity(
                        roomId = roomId,
                        actorId = hostId,
                        targetId = targetUserId,
                        eventType = VoiceEventType.PARTICIPANT_UNBANNED
                    )
                )
            }
        }
        logger.info("Host {} unbanned participant {} in room {}", hostId, targetUserId, roomId)
    }

    fun reportParticipant(reporterId: String, roomId: UUID, request: ReportParticipantRequest) {
        if (request.reportedUserId == reporterId) {
            throw VoiceInvalidStateException("You cannot report yourself")
        }
        val desc = request.description?.trim()?.takeIf { it.isNotEmpty() }
        if (desc != null && desc.length > 500) {
            throw VoiceInvalidStateException("Report description must not exceed 500 characters")
        }

        transactionTemplate.executeWithoutResult {
            val now = Instant.now()
            val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.createdBy != reporterId) {
                participantRepository.findActiveByRoomIdAndUserId(roomId, reporterId)
                    ?: throw VoiceParticipantNotFoundException(roomId, reporterId)
            }

            val recentCount = reportRepository.countByReporterIdAndCreatedAtAfter(reporterId, now.minusSeconds(3600))
            if (recentCount >= 10) {
                throw VoiceInvalidStateException("Report rate limit exceeded; please try again later")
            }

            reportRepository.save(
                VoiceRoomReportEntity(
                    roomId = roomId,
                    reporterId = reporterId,
                    reportedUserId = request.reportedUserId,
                    category = request.category,
                    description = desc,
                    createdAt = now
                )
            )
            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = reporterId,
                    targetId = request.reportedUserId,
                    eventType = VoiceEventType.PARTICIPANT_REPORTED,
                    metadata = mapOf("category" to request.category.name)
                )
            )
        }
        logger.info("Submitted voice room report: roomId={}, target={}, category={}", roomId, request.reportedUserId, request.category)
    }

    private fun requireHostAndNonSelfTarget(roomHostId: String, actorId: String, targetUserId: String) {
        if (roomHostId != actorId) {
            throw VoiceHostPermissionRequiredException()
        }
        if (targetUserId == roomHostId) {
            throw VoiceInvalidStateException("Host cannot be moderated via participant controls")
        }
    }
}
