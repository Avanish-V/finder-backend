package com.iotabuild.campuscircle.Notification.dto

import com.iotabuild.campuscircle.FeedService.Models.DTOs.UpvotedUserResponse
import com.iotabuild.campuscircle.Notification.entity.EntityType
import com.iotabuild.campuscircle.Notification.entity.NotificationType
import java.util.UUID

data class NotificationResponse(
    val id: Long,
    val entityId: UUID,
    val deepLink: String? = null,
    val note: String? = null,
    val senderUid: String,
    val senderName: String,
    val senderImage: String? = null,
    val entityType: EntityType,
    val type: NotificationType,
    val isRead: Boolean,
    val createdAt: String,
    val postTitle: String? = null,
    val postThumbnail: String? = null,
    val title: String? = null,
    val upvoters: List<UpvotedUserResponse> = emptyList()
)
