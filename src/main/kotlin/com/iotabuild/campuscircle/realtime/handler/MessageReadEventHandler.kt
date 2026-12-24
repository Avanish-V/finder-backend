package com.iotabuild.campuscircle.realtime.handler

import com.iotabuild.campuscircle.realtime.model.SocketEvent
import com.iotabuild.campuscircle.realtime.model.SocketEventType
import org.springframework.stereotype.Component
import org.springframework.web.socket.WebSocketSession

@Component
class MessageReadEventHandler(
    private val delegate: MessagesReadEventHandler
) : SocketEventHandler {

    override val eventType = SocketEventType.MESSAGE_READ

    override fun handle(
        session: WebSocketSession,
        event: SocketEvent
    ) {
        delegate.handle(session, event)
    }
}
