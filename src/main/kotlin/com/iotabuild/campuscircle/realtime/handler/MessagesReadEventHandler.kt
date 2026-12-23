package com.iotabuild.campuscircle.realtime.handler

import com.iotabuild.campuscircle.ChatFeature.Service.ChatService
import com.iotabuild.campuscircle.realtime.mapper.PayloadMapper
import com.iotabuild.campuscircle.realtime.model.SocketEvent
import com.iotabuild.campuscircle.realtime.model.SocketEventType
import org.slf4j.LoggerFactory
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Component
import org.springframework.web.socket.WebSocketSession

@Component
class MessagesReadEventHandler(
    private val chatService: ChatService,
    private val payloadMapper: PayloadMapper
) : SocketEventHandler {

    private val log = LoggerFactory.getLogger(MessagesReadEventHandler::class.java)

    override val eventType = SocketEventType.MESSAGES_READ

    override fun handle(
        session: WebSocketSession,
        event: SocketEvent
    ) {
        val readerUid = session.attributes["uid"] as? String
        if (readerUid.isNullOrBlank()) {
            log.warn("Unauthenticated WebSocket session attempted to mark messages as read")
            return
        }

        val payload = try {
            payloadMapper.messagesRead(event)
        } catch (e: Exception) {
            log.warn("Malformed MESSAGES_READ payload from user {}: {}", readerUid, e.message)
            return
        }

        val roomId = payload.roomId
        if (roomId.isBlank()) {
            log.warn("Received MESSAGES_READ with blank roomId from user {}", readerUid)
            return
        }

        try {
            log.info("Processing read receipt from user {} for room {}", readerUid, roomId)
            chatService.markMessagesAsRead(
                roomIdString = roomId,
                userId = readerUid,
                messageIdStrings = payload.messageIds
            )
        } catch (e: AccessDeniedException) {
            log.warn("Access denied: user {} is not authorized to mark room {} as read", readerUid, roomId)
        } catch (e: IllegalArgumentException) {
            log.warn("Invalid read receipt request from user {} for room {}: {}", readerUid, roomId, e.message)
        } catch (e: Exception) {
            log.error("Unexpected error handling MESSAGES_READ for user {} in room {}: {}", readerUid, roomId, e.message)
        }
    }
}
