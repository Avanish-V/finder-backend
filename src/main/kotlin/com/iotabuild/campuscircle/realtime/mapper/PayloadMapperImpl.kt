package com.iotabuild.campuscircle.realtime.mapper

import com.iotabuild.campuscircle.realtime.model.ChatMessagePayload
import com.iotabuild.campuscircle.realtime.model.MessagesReadPayload
import com.iotabuild.campuscircle.realtime.model.SocketEvent
import org.springframework.stereotype.Component

@Component
class PayloadMapperImpl : PayloadMapper {

    override fun chatSendMessage(
        event: SocketEvent
    ): ChatMessagePayload {
        return event.payload as ChatMessagePayload
    }

    override fun messagesRead(
        event: SocketEvent
    ): MessagesReadPayload {
        return when (val p = event.payload) {
            is MessagesReadPayload -> p
            else -> throw IllegalArgumentException("Expected MessagesReadPayload but got ${p::class.java.simpleName}")
        }
    }
}
