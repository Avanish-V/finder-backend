package com.iotabuild.campuscircle.realtime.model

data class MessagesReadPayload(
    val roomId: String = "",
    val readerId: String = "",
    val messageIds: List<String> = emptyList()
) : SocketPayload
