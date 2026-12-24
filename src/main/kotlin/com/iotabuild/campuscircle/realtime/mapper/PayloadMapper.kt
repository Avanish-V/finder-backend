package com.iotabuild.campuscircle.realtime.mapper

import com.iotabuild.campuscircle.realtime.model.ChatMessagePayload
import com.iotabuild.campuscircle.realtime.model.MessagesReadPayload
import com.iotabuild.campuscircle.realtime.model.SocketEvent

interface PayloadMapper {
    fun chatSendMessage(
        event: SocketEvent
    ): ChatMessagePayload

    fun messagesRead(
        event: SocketEvent
    ): MessagesReadPayload
}
