package com.iotabuild.campuscircle.voice.moderation.domain

import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "voice_room_bans",
    uniqueConstraints = [UniqueConstraint(name = "uk_voice_room_bans_room_user", columnNames = ["room_id", "banned_user_id"])]
)
class VoiceRoomBanEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "room_id", nullable = false)
    val roomId: UUID,

    @Column(name = "banned_user_id", nullable = false, length = 255)
    val bannedUserId: String,

    @Column(name = "moderator_id", nullable = false, length = 255)
    var moderatorId: String,

    @Column(name = "reason", columnDefinition = "TEXT")
    var reason: String? = null,

    @Column(name = "expires_at")
    var expiresAt: Instant? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()
) {
    fun isActiveAt(now: Instant = Instant.now()): Boolean =
        expiresAt == null || expiresAt!!.isAfter(now)
}
