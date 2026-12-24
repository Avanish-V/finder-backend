package com.iotabuild.campuscircle.notifications.push.domain.model

import java.time.Instant
import java.util.UUID

enum class PushOutboxStatus {
    PENDING,
    PROCESSING,
    PUBLISHED,
    FAILED
}

enum class PushDeliveryStatus {
    PROCESSING,
    SENT,
    RETRYABLE_FAILURE,
    PERMANENT_FAILURE,
    SUPPRESSED
}

enum class PushEventCategory {
    CHAT,
    MATCH,
    COLLAB,
    FEED,
    SYSTEM
}

enum class PushEventType(val category: PushEventCategory) {
    LIKE(PushEventCategory.FEED),
    COMMENT(PushEventCategory.FEED),
    REPLY(PushEventCategory.FEED),
    MENTION(PushEventCategory.FEED),
    CONNECT_REQUEST(PushEventCategory.MATCH),
    CONNECTION_ACCEPTED(PushEventCategory.MATCH),
    SWIPE_MATCH_CREATED(PushEventCategory.MATCH),
    MESSAGE(PushEventCategory.CHAT),
    COLLABORATION_REQUEST(PushEventCategory.COLLAB),
    PROJECT_FEEDBACK(PushEventCategory.COLLAB),
    REPLIED_ON_FEEDBACK(PushEventCategory.COLLAB),
    AURA_APPRECIATION(PushEventCategory.FEED),
    AURA_LEVEL_UP(PushEventCategory.SYSTEM),
    AURA_MILESTONE(PushEventCategory.SYSTEM),
    SYSTEM(PushEventCategory.SYSTEM)
}

data class PushEventData(
    val title: String,
    val body: String,
    val notificationId: Long? = null,
    val deepLink: String? = null,
    val entityType: String? = null,
    val entityId: String? = null
)

data class PushEventEnvelope(
    val eventId: UUID,
    val eventType: String,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val recipientUserId: String,
    val actorUserId: String? = null,
    val aggregateType: String,
    val aggregateId: String,
    val occurredAt: Instant,
    val data: PushEventData
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class NotificationPreferences(
    val userId: String,
    val pushEnabled: Boolean = true,
    val chatPushEnabled: Boolean = true,
    val matchPushEnabled: Boolean = true,
    val collabPushEnabled: Boolean = true,
    val feedPushEnabled: Boolean = true,
    val swipeNoteEmailEnabled: Boolean = true
)
