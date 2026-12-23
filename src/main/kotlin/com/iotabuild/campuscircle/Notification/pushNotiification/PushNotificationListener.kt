package com.iotabuild.campuscircle.Notification.pushNotiification

import com.iotabuild.campuscircle.Notification.event.NotificationCreatedEvent
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

@Component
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