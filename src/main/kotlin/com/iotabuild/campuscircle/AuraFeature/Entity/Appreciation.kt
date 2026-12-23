package com.iotabuild.campuscircle.AuraFeature.Entity

import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

/**
 * Tracks appreciation given to posts and comments.
 * Prevents duplicate appreciation and enables appreciation history.
 */
@Entity
@Table(
    name = "appreciations",
    indexes = [
        Index(name = "idx_appreciations_sender", columnList = "sender_id"),
        Index(name = "idx_appreciations_receiver", columnList = "receiver_id,created_at"),
        Index(name = "idx_appreciations_target", columnList = "target_type,target_id"),
        Index(name = "idx_appreciations_unique_sender_target", columnList = "sender_id,target_type,target_id", unique = true)
    ]
)
data class Appreciation(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "sender_id", nullable = false)
    val senderId: String,

    @Column(name = "receiver_id", nullable = false)
    val receiverId: String,

    @Column(name = "target_type", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    val targetType: AppreciationTargetType,

    @Column(name = "target_id", nullable = false)
    val targetId: String,

    @Column(columnDefinition = "TEXT")
    val message: String? = null,

    @Column(name = "points_awarded", nullable = false)
    val pointsAwarded: Int = 0,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now()
)

enum class AppreciationTargetType {
    POST,
    COMMENT
}
