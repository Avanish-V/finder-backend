package com.iotabuild.campuscircle.notifications.push.infrastructure.fcm

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Notification
import com.iotabuild.campuscircle.UserService.Service.DeviceTokenService
import com.iotabuild.campuscircle.notifications.push.application.port.PushNotificationProvider
import com.iotabuild.campuscircle.notifications.push.application.port.PushProviderResult
import com.iotabuild.campuscircle.notifications.push.application.port.PushSendCommand
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component

@Component
class FcmPushNotificationAdapter(
    private val deviceTokenService: DeviceTokenService,
    private val firebaseMessaging: FirebaseMessaging
) : PushNotificationProvider {

    private val log = LoggerFactory.getLogger(FcmPushNotificationAdapter::class.java)

    override fun send(command: PushSendCommand): PushProviderResult {
        val tokens = deviceTokenService.getActiveTokens(command.recipientUserId)
        if (tokens.isEmpty()) {
            return PushProviderResult.NoActiveDevices
        }

        var firstMessageId: String? = null
        var anySuccess = false
        var anyRetryable = false
        val failureReasons = mutableListOf<String>()

        for (token in tokens) {
            val message = Message.builder()
                .setToken(token.fcmToken)
                .setNotification(
                    Notification.builder()
                        .setTitle(command.title)
                        .setBody(command.body)
                        .build()
                )
                .putAllData(command.data)
                .build()

            try {
                val messageId = firebaseMessaging.send(message)
                anySuccess = true
                if (firstMessageId == null) {
                    firstMessageId = messageId
                }
            } catch (ex: FirebaseMessagingException) {
                when (ex.messagingErrorCode) {
                    MessagingErrorCode.UNREGISTERED -> {
                        log.warn("Deactivating unregistered FCM token for eventId={}", command.eventId)
                        runCatching { deviceTokenService.handleInvalidToken(token.fcmToken) }
                            .onFailure { cleanupEx ->
                                log.error("Failed removing unregistered token for eventId={}: {}", command.eventId, cleanupEx.message)
                            }
                        failureReasons.add("UNREGISTERED")
                    }
                    MessagingErrorCode.INVALID_ARGUMENT,
                    MessagingErrorCode.SENDER_ID_MISMATCH -> {
                        log.warn("Permanent FCM error [{}] for eventId={}", ex.messagingErrorCode, command.eventId)
                        failureReasons.add(ex.messagingErrorCode?.name ?: "PERMANENT_FCM_ERROR")
                    }
                    else -> {
                        anyRetryable = true
                        log.warn("Retryable FCM error [{}] for eventId={}", ex.messagingErrorCode, command.eventId)
                        failureReasons.add(ex.messagingErrorCode?.name ?: "RETRYABLE_FCM_ERROR")
                    }
                }
            }
        }

        return when {
            anySuccess -> PushProviderResult.Sent(firstMessageId)
            anyRetryable -> PushProviderResult.RetryableFailure(failureReasons.distinct().joinToString(","))
            else -> PushProviderResult.PermanentFailure(failureReasons.distinct().joinToString(","))
        }
    }
}
