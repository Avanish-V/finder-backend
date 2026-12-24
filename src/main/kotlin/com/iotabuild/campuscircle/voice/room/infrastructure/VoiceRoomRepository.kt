package com.iotabuild.campuscircle.voice.room.infrastructure

import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.room.domain.VoiceRoomEntity
import jakarta.persistence.LockModeType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface VoiceRoomRepository : JpaRepository<VoiceRoomEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM VoiceRoomEntity r WHERE r.id = :id")
    fun findByIdForUpdate(@Param("id") id: UUID): VoiceRoomEntity?

    fun findByLivekitRoomName(livekitRoomName: String): VoiceRoomEntity?

    fun findByIdAndIsDeletedFalse(id: UUID): VoiceRoomEntity?

    fun findByVisibilityAndStatusAndIsDeletedFalseOrderByCreatedAtDesc(
        visibility: RoomVisibility,
        status: RoomStatus,
        pageable: Pageable
    ): Page<VoiceRoomEntity>

    fun findByVisibilityAndStatusAndIsDeletedFalseAndTitleContainingIgnoreCaseOrderByCreatedAtDesc(
        visibility: RoomVisibility,
        status: RoomStatus,
        title: String,
        pageable: Pageable
    ): Page<VoiceRoomEntity>

    fun findByCreatedByAndIsDeletedFalseOrderByCreatedAtDesc(
        createdBy: String,
        pageable: Pageable
    ): Page<VoiceRoomEntity>

    fun findByIdInAndIsDeletedFalseAndStatusInOrderByCreatedAtDesc(
        ids: Collection<UUID>,
        statuses: Collection<RoomStatus>,
        pageable: Pageable
    ): Page<VoiceRoomEntity>

    fun findByStatusIn(statuses: Collection<RoomStatus>): List<VoiceRoomEntity>

    fun findByIsDeletedTrueAndStatusIn(statuses: Collection<RoomStatus>): List<VoiceRoomEntity>

    fun findByStatus(status: RoomStatus): List<VoiceRoomEntity>

    @Query(
        """
        SELECT r FROM VoiceRoomEntity r
        WHERE r.status = com.iotabuild.campuscircle.voice.common.model.RoomStatus.ACTIVE
          AND r.hostDisconnectedAt IS NOT NULL
          AND r.hostDisconnectedAt <= :cutoff
        """
    )
    fun findActiveRoomsWithExpiredHostGrace(@Param("cutoff") cutoff: Instant): List<VoiceRoomEntity>

    fun findByStatusAndCreatedAtBefore(status: RoomStatus, cutoff: Instant): List<VoiceRoomEntity>
}
