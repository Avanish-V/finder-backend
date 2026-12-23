package com.iotabuild.campuscircle.voice.participant.infrastructure

import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.participant.domain.VoiceRoomParticipantEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface VoiceRoomParticipantRepository : JpaRepository<VoiceRoomParticipantEntity, UUID> {

    fun findAllByUserIdAndStatusIn(
        userId: String,
        statuses: Collection<ParticipantStatus>
    ): List<VoiceRoomParticipantEntity>

    @Query(
        """
        SELECT p FROM VoiceRoomParticipantEntity p
        WHERE p.roomId = :roomId
          AND p.userId = :userId
          AND p.status IN (
            com.iotabuild.campuscircle.voice.common.model.ParticipantStatus.JOINING,
            com.iotabuild.campuscircle.voice.common.model.ParticipantStatus.CONNECTED
          )
        """
    )
    fun findActiveByRoomIdAndUserId(
        @Param("roomId") roomId: UUID,
        @Param("userId") userId: String
    ): VoiceRoomParticipantEntity?

    fun findByRoomIdAndLivekitIdentityAndStatusIn(
        roomId: UUID,
        livekitIdentity: String,
        statuses: Collection<ParticipantStatus>
    ): VoiceRoomParticipantEntity?

    @Query(
        """
        SELECT COUNT(p) FROM VoiceRoomParticipantEntity p
        WHERE p.roomId = :roomId
          AND (
            p.status = com.iotabuild.campuscircle.voice.common.model.ParticipantStatus.CONNECTED
            OR (
              p.status = com.iotabuild.campuscircle.voice.common.model.ParticipantStatus.JOINING
              AND (p.reservationExpiresAt IS NULL OR p.reservationExpiresAt > :now)
            )
          )
        """
    )
    fun countOccupiedSlots(
        @Param("roomId") roomId: UUID,
        @Param("now") now: Instant
    ): Long

    @Query(
        """
        SELECT p FROM VoiceRoomParticipantEntity p
        WHERE p.roomId = :roomId
          AND p.status IN :statuses
        ORDER BY p.role ASC, p.joinedAt ASC NULLS LAST, p.createdAt ASC
        """
    )
    fun findByRoomIdAndStatusIn(
        @Param("roomId") roomId: UUID,
        @Param("statuses") statuses: Collection<ParticipantStatus>,
        pageable: Pageable
    ): Page<VoiceRoomParticipantEntity>

    fun findAllByRoomIdAndStatusIn(
        roomId: UUID,
        statuses: Collection<ParticipantStatus>
    ): List<VoiceRoomParticipantEntity>

    @Query(
        """
        SELECT p FROM VoiceRoomParticipantEntity p
        WHERE p.status = com.iotabuild.campuscircle.voice.common.model.ParticipantStatus.JOINING
          AND p.reservationExpiresAt IS NOT NULL
          AND p.reservationExpiresAt <= :now
        """
    )
    fun findExpiredReservations(@Param("now") now: Instant): List<VoiceRoomParticipantEntity>
}
