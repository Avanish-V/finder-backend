package com.iotabuild.campuscircle.voice.moderation.infrastructure

import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomBanEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface VoiceRoomBanRepository : JpaRepository<VoiceRoomBanEntity, UUID> {

    fun findByRoomIdAndBannedUserId(roomId: UUID, bannedUserId: String): VoiceRoomBanEntity?

    @Query(
        """
        SELECT CASE WHEN COUNT(b) > 0 THEN true ELSE false END
        FROM VoiceRoomBanEntity b
        WHERE b.roomId = :roomId
          AND b.bannedUserId = :userId
          AND (b.expiresAt IS NULL OR b.expiresAt > :now)
        """
    )
    fun isUserBanned(
        @Param("roomId") roomId: UUID,
        @Param("userId") userId: String,
        @Param("now") now: Instant
    ): Boolean

    fun deleteByRoomIdAndBannedUserId(roomId: UUID, bannedUserId: String): Long
}
