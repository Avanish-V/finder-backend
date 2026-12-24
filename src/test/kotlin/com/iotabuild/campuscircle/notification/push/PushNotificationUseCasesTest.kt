package com.iotabuild.campuscircle.notifications.push

import com.amazonaws.services.lambda.runtime.events.SQSEvent
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import com.iotabuild.campuscircle.notifications.push.application.port.BatchPublishResult
import com.iotabuild.campuscircle.notifications.push.application.port.ClaimedPushOutboxEvent
import com.iotabuild.campuscircle.notifications.push.application.port.DeliveryClaimResult
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import com.iotabuild.campuscircle.notifications.push.application.port.PushDeliveryStore
import com.iotabuild.campuscircle.notifications.push.application.port.PushNotificationProvider
import com.iotabuild.campuscircle.notifications.push.application.port.PushOutboxPort
import com.iotabuild.campuscircle.notifications.push.application.port.PushProviderResult
import com.iotabuild.campuscircle.notifications.push.application.port.PushQueuePublisher
import com.iotabuild.campuscircle.notifications.push.application.port.PushSendCommand
import com.iotabuild.campuscircle.notifications.push.application.service.ProcessPushMessageUseCase
import com.iotabuild.campuscircle.notifications.push.application.service.PublishPendingPushEventsUseCase
import com.iotabuild.campuscircle.notifications.push.application.service.PushProcessOutcome
import com.iotabuild.campuscircle.notifications.push.domain.model.NotificationPreferences
import com.iotabuild.campuscircle.notifications.push.domain.model.PushDeliveryStatus
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventData
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventEnvelope
import com.iotabuild.campuscircle.notifications.push.infrastructure.lambda.PushWorkerHandler
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.UUID

class PushNotificationUseCasesTest {

    private val objectMapper = ObjectMapper()
        .registerKotlinModule()
        .registerModule(JavaTimeModule())

    private fun sampleEnvelope(
        eventType: String = "CONNECT_REQUEST",
        schemaVersion: Int = 1,
        recipientUserId: String = "user-2"
    ) = PushEventEnvelope(
        eventId = UUID.randomUUID(),
        eventType = eventType,
        schemaVersion = schemaVersion,
        recipientUserId = recipientUserId,
        actorUserId = "user-1",
        aggregateType = "CHAT",
        aggregateId = UUID.randomUUID().toString(),
        occurredAt = Instant.now(),
        data = PushEventData(
            title = "Connection Request",
            body = "User 1 sent you a connection request",
            notificationId = 42L,
            deepLink = "/chat/123"
        )
    )

    @Test
    fun `publisher handles partial batch failure without marking failed item published`() {
        val id1 = UUID.randomUUID()
        val id2 = UUID.randomUUID()
        val published = mutableSetOf<UUID>()
        val failedUpdates = mutableMapOf<UUID, Boolean>()

        val outbox = object : PushOutboxPort {
            override fun enqueue(envelope: PushEventEnvelope) = Unit
            override fun claimPendingBatch(batchSize: Int, now: Instant) = listOf(
                ClaimedPushOutboxEvent(id1, sampleEnvelope(), 0),
                ClaimedPushOutboxEvent(id2, sampleEnvelope(), 0)
            )
            override fun markPublished(eventIds: Collection<UUID>, publishedAt: Instant) {
                published.addAll(eventIds)
            }
            override fun markFailed(eventId: UUID, nextAttemptCount: Int, nextAttemptAt: Instant, error: String, permanent: Boolean) {
                failedUpdates[eventId] = permanent
            }
            override fun reclaimStaleProcessing(staleBefore: Instant) = 0
        }

        val queuePublisher = object : PushQueuePublisher {
            override fun publishBatch(events: List<ClaimedPushOutboxEvent>) = BatchPublishResult(
                succeededIds = setOf(id1),
                failed = mapOf(id2 to "ServiceUnavailable")
            )
        }

        val count = PublishPendingPushEventsUseCase(outbox, queuePublisher).publishNextBatch()
        assertEquals(1, count)
        assertEquals(setOf(id1), published)
        assertEquals(mapOf(id2 to false), failedUpdates)
    }

    @Test
    fun `worker skips duplicate already-sent event without calling provider`() {
        var providerCalls = 0
        val deliveryStore = object : PushDeliveryStore {
            override fun tryClaim(eventId: UUID, recipientUserId: String, channel: String, staleBefore: Instant) =
                DeliveryClaimResult.ALREADY_SENT_OR_SUPPRESSED
            override fun updateStatus(eventId: UUID, recipientUserId: String, status: PushDeliveryStatus, providerMessageId: String?, error: String?, channel: String) = Unit
        }
        val prefPort = object : NotificationPreferencePort {
            override fun getOrDefault(userId: String) = NotificationPreferences(userId)
            override fun upsert(preferences: NotificationPreferences) = preferences
        }
        val provider = object : PushNotificationProvider {
            override fun send(command: PushSendCommand): PushProviderResult {
                providerCalls++
                return PushProviderResult.Sent("msg-1")
            }
        }

        val outcome = ProcessPushMessageUseCase(deliveryStore, prefPort, provider).process(sampleEnvelope())
        assertEquals(PushProcessOutcome.Ack, outcome)
        assertEquals(0, providerCalls)
    }

    @Test
    fun `worker suppresses push when user disabled match push preference`() {
        var recordedStatus: PushDeliveryStatus? = null
        val deliveryStore = object : PushDeliveryStore {
            override fun tryClaim(eventId: UUID, recipientUserId: String, channel: String, staleBefore: Instant) =
                DeliveryClaimResult.CLAIMED
            override fun updateStatus(eventId: UUID, recipientUserId: String, status: PushDeliveryStatus, providerMessageId: String?, error: String?, channel: String) {
                recordedStatus = status
            }
        }
        val prefPort = object : NotificationPreferencePort {
            override fun getOrDefault(userId: String) = NotificationPreferences(userId, matchPushEnabled = false)
            override fun upsert(preferences: NotificationPreferences) = preferences
        }
        val provider = object : PushNotificationProvider {
            override fun send(command: PushSendCommand) = error("Should not send when suppressed")
        }

        val outcome = ProcessPushMessageUseCase(deliveryStore, prefPort, provider).process(sampleEnvelope("CONNECT_REQUEST"))
        assertEquals(PushProcessOutcome.Ack, outcome)
        assertEquals(PushDeliveryStatus.SUPPRESSED, recordedStatus)
    }

    @Test
    fun `worker acks poison unknown event type as permanent failure`() {
        var recordedStatus: PushDeliveryStatus? = null
        val deliveryStore = object : PushDeliveryStore {
            override fun tryClaim(eventId: UUID, recipientUserId: String, channel: String, staleBefore: Instant) =
                DeliveryClaimResult.CLAIMED
            override fun updateStatus(eventId: UUID, recipientUserId: String, status: PushDeliveryStatus, providerMessageId: String?, error: String?, channel: String) {
                recordedStatus = status
            }
        }
        val prefPort = object : NotificationPreferencePort {
            override fun getOrDefault(userId: String) = NotificationPreferences(userId)
            override fun upsert(preferences: NotificationPreferences) = preferences
        }
        val provider = object : PushNotificationProvider {
            override fun send(command: PushSendCommand) = error("Should not send")
        }

        val outcome = ProcessPushMessageUseCase(deliveryStore, prefPort, provider).process(sampleEnvelope("UNKNOWN_EVENT"))
        assertEquals(PushProcessOutcome.Ack, outcome)
        assertEquals(PushDeliveryStatus.PERMANENT_FAILURE, recordedStatus)
    }

    @Test
    fun `lambda batch handler returns only failed SQS messageIds`() {
        val okEnv = sampleEnvelope(recipientUserId = "ok-user")
        val failEnv = sampleEnvelope(recipientUserId = "retry-user")

        val deliveryStore = object : PushDeliveryStore {
            override fun tryClaim(eventId: UUID, recipientUserId: String, channel: String, staleBefore: Instant) =
                DeliveryClaimResult.CLAIMED
            override fun updateStatus(eventId: UUID, recipientUserId: String, status: PushDeliveryStatus, providerMessageId: String?, error: String?, channel: String) = Unit
        }
        val prefPort = object : NotificationPreferencePort {
            override fun getOrDefault(userId: String) = NotificationPreferences(userId)
            override fun upsert(preferences: NotificationPreferences) = preferences
        }
        val provider = object : PushNotificationProvider {
            override fun send(command: PushSendCommand): PushProviderResult =
                if (command.recipientUserId == "retry-user") {
                    PushProviderResult.RetryableFailure("FCM_503")
                } else {
                    PushProviderResult.Sent("fcm-1")
                }
        }

        val useCase = ProcessPushMessageUseCase(deliveryStore, prefPort, provider)
        val handler = PushWorkerHandler(
            processorProvider = { useCase },
            objectMapperProvider = { objectMapper }
        )

        val sqsEvent = SQSEvent().apply {
            records = listOf(
                SQSEvent.SQSMessage().apply {
                    messageId = "sqs-ok"
                    body = objectMapper.writeValueAsString(okEnv)
                },
                SQSEvent.SQSMessage().apply {
                    messageId = "sqs-fail"
                    body = objectMapper.writeValueAsString(failEnv)
                }
            )
        }

        val response = handler.handleRequest(sqsEvent, null)
        assertEquals(1, response.batchItemFailures.size)
        assertTrue(response.batchItemFailures.any { it.itemIdentifier == "sqs-fail" })
    }
}
