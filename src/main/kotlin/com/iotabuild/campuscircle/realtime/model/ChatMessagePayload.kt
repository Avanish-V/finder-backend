package com.iotabuild.campuscircle.realtime.model

import java.util.UUID

data class ChatMessagePayload(
    val messageId: UUID,
    val roomId: String,
    val recipientId: String,
    val text: String?,
    val attachmentUrl: String?
) : SocketPayload