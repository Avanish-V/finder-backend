package com.iotabuild.campuscircle.voice.room.application

import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.voice.common.exception.LiveKitUnavailableException
import com.iotabuild.campuscircle.voice.common.exception.VoiceHostPermissionRequiredException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidStateException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomEndedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotFoundException
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import com.iotabuild.campuscircle.voice.common.validation.VoiceValidation
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.livekit.configuration.VoiceProperties
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.domain.VoiceRoomEntity
import com.iotabuild.campuscircle.voice.room.dto.CreateVoiceRoomRequest
import com.iotabuild.campuscircle.voice.room.dto.UpdateVoiceRoomRequest
import com.iotabuild.campuscircle.voice.room.dto.VoiceHostSummary
import com.iotabuild.campuscircle.voice.room.dto.VoiceRoomResponse
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.util.UUID

@Service
class VoiceRoomService(
    private val roomRepository: VoiceRoomRepository,
    private val participantRepository: VoiceRoomParticipantRepository,
    private val eventRepository: VoiceRoomEventRepository,
    private val userRepository: UserRepository,
    private val liveKitGateway: LiveKitGateway,
    private val voiceProperties: VoiceProperties,
    private val transactionTemplate: TransactionTemplate
) {
    private val logger = LoggerFactory.getLogger(VoiceRoomService::class.java)

    fun createRoom(actorId: String, request: CreateVoiceRoomRequest): VoiceRoomResponse {
        if (!voiceProperties.enabled) {
            throw VoiceInvalidStateException("Voice rooms are currently disabled")
        }

        val title = VoiceValidation.normalizeAndValidateTitle(request.title)
        val description = VoiceValidation.normalizeAndValidateDescription(request.description)
        val capacity = voiceProperties.room.defaultCapacity.coerceIn(
            VoiceValidation.MIN_CAPACITY,
            voiceProperties.room.maxCapacity.coerceAtMost(VoiceValidation.MAX_CAPACITY)
        )
        VoiceValidation.validateCapacity(capacity)

        val createdRoom = transactionTemplate.execute {
            if (!userRepository.existsById(actorId)) {
                throw UserNotFoundException("User not found: $actorId")
            }
            val now = Instant.now()
            val livekitName = "voice_${UUID.randomUUID()}"
            val entity = roomRepository.save(
                VoiceRoomEntity(
                    title = title,
                    description = description,
                    createdBy = actorId,
                    livekitRoomName = livekitName,
                    visibility = request.visibility,
                    status = RoomStatus.CREATING,
                    capacity = capacity,
                    createdAt = now,
                    updatedAt = now
                )
            )
            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = entity.id!!,
                    actorId = actorId,
                    eventType = VoiceEventType.ROOM_CREATED,
                    metadata = mapOf("visibility" to request.visibility.name, "capacity" to capacity)
                )
            )
            entity
        } ?: error("Failed to create voice room")

        val roomId = createdRoom.id!!
        try {
            liveKitGateway.createRoom(createdRoom.livekitRoomName, createdRoom.capacity)
        } catch (ex: Exception) {
            transactionTemplate.executeWithoutResult {
                val room = roomRepository.findById(roomId).orElse(null) ?: return@executeWithoutResult
                if (room.status == RoomStatus.CREATING) {
                    room.status = RoomStatus.FAILED
                    room.updatedAt = Instant.now()
                    room.endedAt = room.updatedAt
                    roomRepository.save(room)
                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = actorId,
                            eventType = VoiceEventType.ROOM_FAILED,
                            metadata = mapOf("reason" to "livekit_create_failed")
                        )
                    )
                }
            }
            throw ex as? LiveKitUnavailableException
                ?: LiveKitUnavailableException("Failed to initialize voice room", ex)
        }

        val activeRoom = transactionTemplate.execute {
            val room = roomRepository.findById(roomId).orElseThrow { VoiceRoomNotFoundException(roomId) }
            VoiceValidation.validateTransition(room.status, RoomStatus.ACTIVE)
            room.status = RoomStatus.ACTIVE
            room.updatedAt = Instant.now()
            val saved = roomRepository.save(room)
            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = actorId,
                    eventType = VoiceEventType.ROOM_ACTIVATED
                )
            )
            saved
        } ?: error("Failed to activate voice room")

        logger.info("Voice room created: roomId={}, createdBy={}, visibility={}", roomId, actorId, activeRoom.visibility)
        return toRoomResponse(activeRoom, actorId)
    }

    fun discoverPublicRooms(actorId: String, search: String?, pageable: Pageable): Page<VoiceRoomResponse> {
        val normalizedSearch = search?.trim()?.takeIf { it.isNotEmpty() }
        val page = if (normalizedSearch == null) {
            roomRepository.findByVisibilityAndStatusAndIsDeletedFalseOrderByCreatedAtDesc(
                visibility = RoomVisibility.PUBLIC,
                status = RoomStatus.ACTIVE,
                pageable = pageable
            )
        } else {
            roomRepository.findByVisibilityAndStatusAndIsDeletedFalseAndTitleContainingIgnoreCaseOrderByCreatedAtDesc(
                visibility = RoomVisibility.PUBLIC,
                status = RoomStatus.ACTIVE,
                title = normalizedSearch,
                pageable = pageable
            )
        }
        return page.map { toRoomResponse(it, actorId) }
    }

    fun listJoinedRooms(actorId: String, pageable: Pageable): Page<VoiceRoomResponse> {
        val activeMemberships = participantRepository.findAllByUserIdAndStatusIn(
            actorId,
            listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
        )
        val roomIds = activeMemberships.map { it.roomId }.distinct()
        if (roomIds.isEmpty()) {
            return PageImpl(emptyList(), pageable, 0)
        }
        val page = roomRepository.findByIdInAndIsDeletedFalseAndStatusInOrderByCreatedAtDesc(
            ids = roomIds,
            statuses = listOf(RoomStatus.ACTIVE),
            pageable = pageable
        )
        return page.map { toRoomResponse(it, actorId) }
    }

    fun listCreatedRooms(actorId: String, pageable: Pageable): Page<VoiceRoomResponse> {
        val page = roomRepository.findByCreatedByAndIsDeletedFalseOrderByCreatedAtDesc(actorId, pageable)
        return page.map { toRoomResponse(it, actorId) }
    }

    fun getRoom(actorId: String, roomId: UUID): VoiceRoomResponse {
        val room = roomRepository.findByIdAndIsDeletedFalse(roomId) ?: throw VoiceRoomNotFoundException(roomId)
        return toRoomResponse(room, actorId)
    }

    fun updateRoom(actorId: String, roomId: UUID, request: UpdateVoiceRoomRequest): VoiceRoomResponse {
        val updated = transactionTemplate.execute {
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.isDeleted) throw VoiceRoomNotFoundException(roomId)
            if (room.createdBy != actorId) throw VoiceHostPermissionRequiredException()
            if (room.status.isTerminal() || room.status == RoomStatus.ENDING) {
                throw VoiceRoomEndedException(roomId)
            }
            request.title?.let { room.title = VoiceValidation.normalizeAndValidateTitle(it) }
            if (request.description != null) {
                room.description = VoiceValidation.normalizeAndValidateDescription(request.description)
            }
            request.visibility?.let { room.visibility = it }
            room.updatedAt = Instant.now()
            val saved = roomRepository.save(room)
            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = actorId,
                    eventType = VoiceEventType.ROOM_UPDATED
                )
            )
            saved
        } ?: error("Failed to update voice room")

        return toRoomResponse(updated, actorId)
    }

    fun endRoom(actorId: String, roomId: UUID): VoiceRoomResponse {
        return closeRoomInternal(actorId, roomId, softDelete = false)
    }

    fun softDeleteRoom(actorId: String, roomId: UUID) {
        closeRoomInternal(actorId, roomId, softDelete = true)
    }

    private fun closeRoomInternal(actorId: String, roomId: UUID, softDelete: Boolean): VoiceRoomResponse {
        val transition = transactionTemplate.execute {
            val room = roomRepository.findByIdForUpdate(roomId) ?: throw VoiceRoomNotFoundException(roomId)
            if (room.createdBy != actorId) {
                throw VoiceHostPermissionRequiredException()
            }
            val now = Instant.now()
            if (softDelete && !room.isDeleted) {
                room.isDeleted = true
                room.deletedAt = now
                room.deletedBy = actorId
                room.updatedAt = now
                eventRepository.save(
                    VoiceRoomEventEntity(
                        roomId = roomId,
                        actorId = actorId,
                        eventType = VoiceEventType.ROOM_SOFT_DELETED
                    )
                )
            }

            if (room.status == RoomStatus.ENDED || room.status == RoomStatus.FAILED) {
                return@execute roomRepository.save(room) to false
            }

            room.status = RoomStatus.ENDING
            room.updatedAt = now
            room.hostDisconnectedAt = null
            val saved = roomRepository.save(room)

            val activeParticipants = participantRepository.findAllByRoomIdAndStatusIn(
                roomId,
                listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
            )
            activeParticipants.forEach { participant ->
                participant.status = ParticipantStatus.LEFT
                participant.leftAt = now
                participant.updatedAt = now
            }
            participantRepository.saveAll(activeParticipants)

            eventRepository.save(
                VoiceRoomEventEntity(
                    roomId = roomId,
                    actorId = actorId,
                    eventType = VoiceEventType.ROOM_ENDING
                )
            )
            saved to true
        } ?: error("Failed to close voice room")

        val (endingRoom, needsLiveKitCleanup) = transition
        if (!needsLiveKitCleanup) {
            return toRoomResponse(endingRoom, actorId)
        }

        val lkClosed = runCatching {
            liveKitGateway.sendRoomData(
                endingRoom.livekitRoomName,
                """{"type":"ROOM_ENDED","roomId":"$roomId"}"""
            )
            liveKitGateway.deleteRoom(endingRoom.livekitRoomName)
        }.isSuccess

        val finalRoom = if (lkClosed) {
            transactionTemplate.execute {
                val room = roomRepository.findByIdForUpdate(roomId) ?: return@execute endingRoom
                if (room.status == RoomStatus.ENDING) {
                    val now = Instant.now()
                    room.status = RoomStatus.ENDED
                    room.endedAt = now
                    room.updatedAt = now
                    val saved = roomRepository.save(room)
                    eventRepository.save(
                        VoiceRoomEventEntity(
                            roomId = roomId,
                            actorId = actorId,
                            eventType = VoiceEventType.ROOM_ENDED
                        )
                    )
                    saved
                } else {
                    room
                }
            } ?: endingRoom
        } else {
            // Keep status = ENDING so EventBridge reconciliation finishes LiveKit cleanup
            endingRoom
        }

        logger.info("Voice room closed: roomId={}, softDelete={}, status={}", roomId, softDelete, finalRoom.status)
        return toRoomResponse(finalRoom, actorId)
    }

    internal fun toRoomResponse(room: VoiceRoomEntity, viewerId: String): VoiceRoomResponse {
        val roomId = room.id!!
        val count = if (room.status.isTerminal() || room.status == RoomStatus.ENDING || room.isDeleted) 0 else {
            participantRepository.countOccupiedSlots(roomId, Instant.now()).toInt()
        }
        val viewerMembership = participantRepository.findActiveByRoomIdAndUserId(roomId, viewerId)
        val hostUser = userRepository.findById(room.createdBy).orElse(null)
        return VoiceRoomResponse(
            id = roomId,
            title = room.title,
            description = room.description,
            visibility = room.visibility,
            status = room.status,
            capacity = room.capacity,
            participantCount = count,
            host = VoiceHostSummary(
                userId = room.createdBy,
                name = hostUser?.name?.ifBlank { "Host" } ?: "Host",
                image = hostUser?.image,
                isVerified = hostUser?.isVerified ?: false
            ),
            isHost = room.createdBy == viewerId,
            myStageStatus = viewerMembership?.stageStatus,
            createdAt = room.createdAt,
            endedAt = room.endedAt
        )
    }
}
