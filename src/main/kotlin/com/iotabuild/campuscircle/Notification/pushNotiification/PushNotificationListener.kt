package com.iotabuild.campuscircle.Notification.pushNotiification

import com.iotabuild.campuscircle.Notification.event.NotificationCreatedEvent
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

@Component
@ConditionalOnProperty(name = ["collabit.notifications.push.legacy-async-enabled"], havingValue = "true")
class PushNotificationListener(
    private val pushNotificationService: PushNotificationService

) {
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun onNotificationCreated(
        event: NotificationCreatedEvent
    ) {
        pushNotificationService.send(
            event.notificationId
        )
    }
}