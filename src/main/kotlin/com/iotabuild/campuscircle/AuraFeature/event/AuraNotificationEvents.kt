package com.iotabuild.campuscircle.AuraFeature.event

import com.iotabuild.campuscircle.AuraFeature.Entity.AppreciationTargetType
import com.iotabuild.campuscircle.Notification.entity.EntityType
import com.iotabuild.campuscircle.Notification.event.NotificationEvent
import com.iotabuild.campuscircle.Notification.entity.NotificationType
import java.util.UUID

/**
 * Notification event when someone appreciates your post or comment.
 */
data class AppreciationReceivedEvent(
    override val receiverUid: String,
    override val senderUid: String,
    override val postId: UUID,
    val targetType: AppreciationTargetType,
    val targetId: UUID,
    val pointsAwarded: Int,
    val message: String?
) : NotificationEvent(
    receiverUid = receiverUid,
    senderUid = senderUid,
    notificationType = NotificationType.AURA_APPRECIATION,
    entityType = if (targetType == AppreciationTargetType.POST) EntityType.POST else EntityType.COMMENT,
    postId = postId
)

/**
 * Notification event when user reaches a new Aura level.
 */
data class LevelUpEvent(
    override val receiverUid: String,
    val newLevel: String,
    val newLevelDisplayName: String,
    val totalPoints: Int
) : NotificationEvent(
    receiverUid = receiverUid,
    senderUid = "SYSTEM",
    notificationType = NotificationType.AURA_LEVEL_UP,
    entityType = EntityType.POST, // Not relevant for system notifications
    postId = UUID.randomUUID() // Placeholder
)

/**
 * Notification event when user reaches a streak milestone.
 */
data class StreakMilestoneEvent(
    override val receiverUid: String,
    val milestone: Int,
    val pointsAwarded: Int
) : NotificationEvent(
    receiverUid = receiverUid,
    senderUid = "SYSTEM",
    notificationType = NotificationType.AURA_MILESTONE,
    entityType = EntityType.POST, // Not relevant for system notifications
    postId = UUID.randomUUID() // Placeholder
)
