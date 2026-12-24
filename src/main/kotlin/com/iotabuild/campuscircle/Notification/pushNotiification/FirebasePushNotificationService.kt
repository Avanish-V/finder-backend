package com.iotabuild.campuscircle.Notification.pushNotiification

import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingException
import com.google.firebase.messaging.Message
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.Notification
import com.iotabuild.campuscircle.Common.exception.NotificationNotFoundException
import com.iotabuild.campuscircle.Notification.entity.NotificationType
import com.iotabuild.campuscircle.Notification.repository.NotificationRepository
import com.iotabuild.campuscircle.UserService.Service.DeviceTokenService
import com.iotabuild.campuscircle.UserService.Service.UserQueryService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class FirebasePushNotificationService(
    private val notificationRepository: NotificationRepository,
    private val userQueryService: UserQueryService,
    private val deviceTokenService: DeviceTokenService,
    private val firebaseMessaging: FirebaseMessaging
) : PushNotificationService {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun send(notificationId: Long) {
        val notification = notificationRepository.findById(notificationId)
            .orElseThrow { NotificationNotFoundException(notificationId) }

        val tokens = deviceTokenService.getActiveTokens(notification.receiverUid)
        if (tokens.isEmpty()) {
            log.debug("No active FCM tokens for uid={}", notification.receiverUid)
            return
        }

        val sender = userQueryService.getUserOrThrow(notification.senderUid)
        val (title, body) = buildTitleAndBody(notification.type, sender.name, notification.deepLink)

        for (token in tokens) {
            val message = Message.builder()
                .setToken(token.fcmToken)
                .setNotification(
                    Notification.builder()
                        .setTitle(title)
                        .setBody(body)
                        .build()
                )
                .putData("notificationId", notification.id.toString())
                .putData("type", notification.type.name)
                .putData("entityType", notification.entityType.name)
                .putData("entityId", notification.entityId.toString())
                .putData("deepLink", notification.deepLink ?: "")
                .build()

            try {
                firebaseMessaging.send(message)
            } catch (ex: FirebaseMessagingException) {
                when (ex.messagingErrorCode) {
                    MessagingErrorCode.UNREGISTERED -> {
                        log.warn("FCM token unregistered for uid={}, removing token", notification.receiverUid)
                        cleanupInvalidToken(token.fcmToken)
                    }
                    MessagingErrorCode.INVALID_ARGUMENT -> {
                        log.error("FCM invalid argument for notificationId={}: {}", notificationId, ex.message)
                    }
                    else -> {
                        log.error(
                            "FCM send failed for notificationId={} [{}]: {}",
                            notificationId,
                            ex.messagingErrorCode,
                            ex.message
                        )
                    }
                }
            }
        }
    }

    fun sendChatDataMessage(recipientUid: String, messageId: String, roomId: String) {
        val tokens = deviceTokenService.getActiveTokens(recipientUid)
        if (tokens.isEmpty()) {
            log.debug("No active FCM tokens for chat recipient uid={}", recipientUid)
            return
        }
        for (token in tokens) {
            val message = Message.builder()
                .setToken(token.fcmToken)
                .putData("type", "CHAT_MESSAGE")
                .putData("messageId", messageId)
                .putData("roomId", roomId)
                .build()
            try {
                firebaseMessaging.send(message)
                log.debug("Sent FCM chat data message to uid={} messageId={}", recipientUid, messageId)
            } catch (ex: FirebaseMessagingException) {
                when (ex.messagingErrorCode) {
                    MessagingErrorCode.UNREGISTERED -> {
                        log.warn("FCM token unregistered for chat recipient uid={}", recipientUid)
                        cleanupInvalidToken(token.fcmToken)
                    }
                    else -> log.error("FCM chat send failed for uid={}: {}", recipientUid, ex.message)
                }
            }
        }
    }

    private fun cleanupInvalidToken(fcmToken: String) {
        try {
            deviceTokenService.handleInvalidToken(fcmToken)
        } catch (ex: Exception) {
            log.error("Failed to remove unregistered FCM token: {}", ex.message, ex)
        }
    }

    private fun buildTitleAndBody(
        type: NotificationType,
        senderName: String,
        deepLink: String?
    ): Pair<String, String> {
        if (deepLink?.contains("chat") == true) {
            return "Connection Accepted 🎉" to "$senderName accepted your request. Say hello!"
        }
        return when (type) {
            NotificationType.LIKE -> "New Like" to "$senderName liked your post"
            NotificationType.COMMENT -> "New Comment" to "$senderName commented on your post"
            NotificationType.REPLY -> "New Reply" to "$senderName replied to your comment"
            NotificationType.CONNECT_REQUEST -> "Connection Request" to "$senderName sent you a connection request"
            NotificationType.MESSAGE -> "New Message" to "$senderName sent you a message"
            NotificationType.MENTION -> "You were mentioned" to "$senderName mentioned you in a post"
            NotificationType.SYSTEM -> "Notification" to "You have a new notification"
            NotificationType.COLLABORATION_REQUEST -> "Collaboration Request" to "$senderName wants to join you"
            NotificationType.PROJECT_FEEDBACK -> "Collab Feedback" to "$senderName shared feedback on your project"
            NotificationType.REPLIED_ON_FEEDBACK -> "Collab Reply" to "$senderName replied to your feedback"
            NotificationType.AURA_APPRECIATION -> "Aura Appreciation ✨" to "$senderName appreciated your content"
            NotificationType.AURA_LEVEL_UP -> "Aura Level Up! 🎉" to "You've reached a new level!"
            NotificationType.AURA_MILESTONE -> "Aura Milestone 🏆" to "You've achieved a new milestone!"
        }
    }
}
