package com.iotabuild.campuscircle.notifications.push.application.port

import com.iotabuild.campuscircle.notifications.push.domain.model.NotificationPreferences
import com.iotabuild.campuscircle.notifications.push.domain.model.PushDeliveryStatus
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventEnvelope
import java.time.Duration
import java.time.Instant
import java.util.UUID

data class ClaimedPushOutboxEvent(
    val id: UUID,
    val envelope: PushEventEnvelope,
    val attemptCount: Int
)

interface PushOutboxPort {
    fun enqueue(envelope: PushEventEnvelope)
    fun claimPendingBatch(batchSize: Int, now: Instant = Instant.now()): List<ClaimedPushOutboxEvent>
    fun markPublished(eventIds: Collection<UUID>, publishedAt: Instant = Instant.now())
    fun markFailed(eventId: UUID, nextAttemptCount: Int, nextAttemptAt: Instant, error: String, permanent: Boolean)
    fun reclaimStaleProcessing(staleBefore: Instant): Int
}

data class BatchPublishResult(
    val succeededIds: Set<UUID>,
    val failed: Map<UUID, String>
)

interface PushQueuePublisher {
    fun publishBatch(events: List<ClaimedPushOutboxEvent>): BatchPublishResult
}

data class PushSendCommand(
    val eventId: UUID,
    val recipientUserId: String,
    val eventType: String,
    val title: String,
    val body: String,
    val data: Map<String, String>
)

sealed interface PushProviderResult {
    data class Sent(val providerMessageId: String?) : PushProviderResult
    data object NoActiveDevices : PushProviderResult
    data class RetryableFailure(val reason: String) : PushProviderResult
    data class PermanentFailure(val reason: String) : PushProviderResult
}

interface PushNotificationProvider {
    fun send(command: PushSendCommand): PushProviderResult
}

enum class DeliveryClaimResult {
    CLAIMED,
    ALREADY_SENT_OR_SUPPRESSED,
    IN_PROGRESS
}

interface PushDeliveryStore {
    fun tryClaim(eventId: UUID, recipientUserId: String, channel: String = "FCM", staleBefore: Instant = Instant.now().minus(Duration.ofMinutes(2))): DeliveryClaimResult
    fun updateStatus(eventId: UUID, recipientUserId: String, status: PushDeliveryStatus, providerMessageId: String? = null, error: String? = null, channel: String = "FCM")
}

interface NotificationPreferencePort {
    fun getOrDefault(userId: String): NotificationPreferences
    fun upsert(preferences: NotificationPreferences): NotificationPreferences
}
