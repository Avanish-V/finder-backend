package com.iotabuild.campuscircle.realtime.listener

import com.iotabuild.campuscircle.ChatFeature.Models.MessagesReadEvent
import com.iotabuild.campuscircle.realtime.model.MessagesReadPayload
import com.iotabuild.campuscircle.realtime.model.SocketEvent
import com.iotabuild.campuscircle.realtime.model.SocketEventType
import com.iotabuild.campuscircle.realtime.sender.SocketSender
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener

@Component
class MessagesReadSocketListener(
    private val socketSender: SocketSender
) {

    private val log = LoggerFactory.getLogger(MessagesReadSocketListener::class.java)

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    fun onMessagesRead(event: MessagesReadEvent) {
        log.info("Processing MessagesReadEvent after commit: {} receipt group(s)", event.receipts.size)
        for (receipt in event.receipts) {
            try {
                val socketEvent = SocketEvent(
                    eventType = SocketEventType.MESSAGES_READ,
                    payload = MessagesReadPayload(
                        roomId = receipt.roomId,
                        readerId = receipt.readerId,
                        messageIds = receipt.messageIds
                    )
                )
                log.info(
                    "Sending MESSAGES_READ to sender {} for room {} with {} message(s)",
                    receipt.senderId,
                    receipt.roomId,
                    receipt.messageIds.size
                )
                socketSender.sendToUser(receipt.senderId, socketEvent)
            } catch (e: Exception) {
                log.error("Failed to send MESSAGES_READ to user {}: {}", receipt.senderId, e.message, e)
            }
        }
    }
}
