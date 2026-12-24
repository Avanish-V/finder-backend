package com.iotabuild.campuscircle.realtime.model

/**
 * Payload for CHAT_UPDATED WebSocket event
 * Sent when a chat room's status changes (e.g., from PENDING to ACCEPTED)
 */
data class ChatUpdatedPayload(
    val roomId: String,
    val status: String
) : SocketPayload
