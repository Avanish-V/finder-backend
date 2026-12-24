package com.iotabuild.campuscircle.Notification.service.impl

import com.iotabuild.campuscircle.Notification.repository.NotificationRepository
import com.iotabuild.campuscircle.Common.exception.NotificationNotFoundException
import com.iotabuild.campuscircle.Notification.entity.NotificationEntity
import com.iotabuild.campuscircle.Notification.entity.NotificationType
import com.iotabuild.campuscircle.Notification.event.NotificationCreatedEvent
import com.iotabuild.campuscircle.Notification.event.NotificationEvent
import com.iotabuild.campuscircle.Notification.factory.NotificationFactory
import com.iotabuild.campuscircle.Notification.service.NotificationCommandService
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.notifications.push.application.port.PushOutboxPort
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventData
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventEnvelope
import org.springframework.context.ApplicationEventPublisher
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
@Transactional
class NotificationCommandServiceImpl(

    private val notificationFactory: NotificationFactory,
    private val notificationRepository: NotificationRepository,
    private val publisher: ApplicationEventPublisher,
    private val pushOutboxPort: PushOutboxPort? = null,
    private val userRepository: UserRepository? = null

) : NotificationCommandService {

    override fun handle(
        event: NotificationEvent
    ) {

        val strategy =
            notificationFactory.getStrategy(event)

        val notification =
            strategy.create(event)

        val savedNotification =
            notificationRepository.save(notification)

        enqueuePushOutbox(savedNotification)

        publisher.publishEvent(
            NotificationCreatedEvent(

                receiverUid = savedNotification.receiverUid,

                notificationId = savedNotification.id

            )
        )
    }

    private fun enqueuePushOutbox(saved: NotificationEntity) {
        val outbox = pushOutboxPort ?: return
        val senderName = userRepository?.findById(saved.senderUid)?.orElse(null)?.name ?: "Someone"
        val (title, body) = buildTitleAndBody(saved.type, senderName, saved.deepLink)
        outbox.enqueue(
            PushEventEnvelope(
                eventId = UUID.randomUUID(),
                eventType = saved.type.name,
                schemaVersion = PushEventEnvelope.CURRENT_SCHEMA_VERSION,
                recipientUserId = saved.receiverUid,
                actorUserId = saved.senderUid,
                aggregateType = saved.entityType.name,
                aggregateId = saved.entityId.toString(),
                occurredAt = Instant.now(),
                data = PushEventData(
                    title = title,
                    body = body,
                    notificationId = saved.id,
                    deepLink = saved.deepLink,
                    entityType = saved.entityType.name,
                    entityId = saved.entityId.toString()
                )
            )
        )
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

    override fun markRead(
        uid: String,
        notificationId: Long
    ) {

        val notification =
            notificationRepository.findByIdAndReceiverUid(
                notificationId,
                uid
            ) ?: throw NotificationNotFoundException(notificationId)

        if (!notification.isRead) {
            notification.isRead = true
        }
    }

    override fun markAllRead(
        uid: String
    ) {

        notificationRepository.markAllRead(uid)
    }
}