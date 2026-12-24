package com.iotabuild.campuscircle.notifications.push.application.service

import com.iotabuild.campuscircle.notifications.push.application.port.DeliveryClaimResult
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import com.iotabuild.campuscircle.notifications.push.application.port.PushDeliveryStore
import com.iotabuild.campuscircle.notifications.push.application.port.PushNotificationProvider
import com.iotabuild.campuscircle.notifications.push.application.port.PushProviderResult
import com.iotabuild.campuscircle.notifications.push.application.port.PushSendCommand
import com.iotabuild.campuscircle.notifications.push.domain.model.PushDeliveryStatus
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventEnvelope
import com.iotabuild.campuscircle.notifications.push.domain.policy.PushPreferencePolicy
import org.slf4j.LoggerFactory

sealed interface PushProcessOutcome {
    data object Ack : PushProcessOutcome
    data class Retry(val reason: String) : PushProcessOutcome
}

class ProcessPushMessageUseCase(
    private val deliveryStore: PushDeliveryStore,
    private val preferencePort: NotificationPreferencePort,
    private val pushProvider: PushNotificationProvider
) {
    private val log = LoggerFactory.getLogger(ProcessPushMessageUseCase::class.java)

    fun process(envelope: PushEventEnvelope): PushProcessOutcome {
        if (envelope.schemaVersion != PushEventEnvelope.CURRENT_SCHEMA_VERSION) {
            log.error("Unsupported push schemaVersion={} eventId={}", envelope.schemaVersion, envelope.eventId)
            deliveryStore.updateStatus(
                eventId = envelope.eventId,
                recipientUserId = envelope.recipientUserId,
                status = PushDeliveryStatus.PERMANENT_FAILURE,
                error = "Unsupported schemaVersion=${envelope.schemaVersion}"
            )
            return PushProcessOutcome.Ack
        }

        val parsedType = PushPreferencePolicy.parseEventType(envelope.eventType)
        if (parsedType == null) {
            log.error("Unknown push eventType={} eventId={}", envelope.eventType, envelope.eventId)
            deliveryStore.updateStatus(
                eventId = envelope.eventId,
                recipientUserId = envelope.recipientUserId,
                status = PushDeliveryStatus.PERMANENT_FAILURE,
                error = "Unknown eventType=${envelope.eventType}"
            )
            return PushProcessOutcome.Ack
        }

        if (envelope.recipientUserId.isBlank() || envelope.data.title.isBlank() || envelope.data.body.isBlank()) {
            log.error("Invalid push payload fields eventId={}", envelope.eventId)
            deliveryStore.updateStatus(
                eventId = envelope.eventId,
                recipientUserId = envelope.recipientUserId,
                status = PushDeliveryStatus.PERMANENT_FAILURE,
                error = "Missing required payload fields"
            )
            return PushProcessOutcome.Ack
        }

        when (deliveryStore.tryClaim(envelope.eventId, envelope.recipientUserId)) {
            DeliveryClaimResult.ALREADY_SENT_OR_SUPPRESSED -> {
                log.info("Skipping duplicate push delivery eventId={} recipient={}", envelope.eventId, envelope.recipientUserId)
                return PushProcessOutcome.Ack
            }
            DeliveryClaimResult.IN_PROGRESS -> {
                log.info("Push delivery already in progress eventId={} recipient={}", envelope.eventId, envelope.recipientUserId)
                return PushProcessOutcome.Retry("Delivery already in progress")
            }
            DeliveryClaimResult.CLAIMED -> Unit
        }

        val preferences = preferencePort.getOrDefault(envelope.recipientUserId)
        if (!PushPreferencePolicy.isAllowed(parsedType, preferences)) {
            deliveryStore.updateStatus(
                eventId = envelope.eventId,
                recipientUserId = envelope.recipientUserId,
                status = PushDeliveryStatus.SUPPRESSED,
                error = "Suppressed by user notification preferences"
            )
            return PushProcessOutcome.Ack
        }

        val dataMap = buildMap {
            put("eventId", envelope.eventId.toString())
            put("type", envelope.eventType)
            envelope.data.notificationId?.let { put("notificationId", it.toString()) }
            envelope.data.entityType?.let { put("entityType", it) }
            envelope.data.entityId?.let { put("entityId", it) }
            envelope.data.deepLink?.let { put("deepLink", it) }
        }

        val command = PushSendCommand(
            eventId = envelope.eventId,
            recipientUserId = envelope.recipientUserId,
            eventType = envelope.eventType,
            title = envelope.data.title,
            body = envelope.data.body,
            data = dataMap
        )

        return when (val result = pushProvider.send(command)) {
            is PushProviderResult.Sent -> {
                deliveryStore.updateStatus(
                    eventId = envelope.eventId,
                    recipientUserId = envelope.recipientUserId,
                    status = PushDeliveryStatus.SENT,
                    providerMessageId = result.providerMessageId
                )
                PushProcessOutcome.Ack
            }
            PushProviderResult.NoActiveDevices -> {
                deliveryStore.updateStatus(
                    eventId = envelope.eventId,
                    recipientUserId = envelope.recipientUserId,
                    status = PushDeliveryStatus.SUPPRESSED,
                    error = "No active device tokens"
                )
                PushProcessOutcome.Ack
            }
            is PushProviderResult.PermanentFailure -> {
                deliveryStore.updateStatus(
                    eventId = envelope.eventId,
                    recipientUserId = envelope.recipientUserId,
                    status = PushDeliveryStatus.PERMANENT_FAILURE,
                    error = result.reason.take(450)
                )
                PushProcessOutcome.Ack
            }
            is PushProviderResult.RetryableFailure -> {
                deliveryStore.updateStatus(
                    eventId = envelope.eventId,
                    recipientUserId = envelope.recipientUserId,
                    status = PushDeliveryStatus.RETRYABLE_FAILURE,
                    error = result.reason.take(450)
                )
                PushProcessOutcome.Retry(result.reason)
            }
        }
    }
}
