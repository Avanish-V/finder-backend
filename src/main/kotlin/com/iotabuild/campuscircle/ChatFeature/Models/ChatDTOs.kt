package com.iotabuild.campuscircle.ChatFeature.Models

import java.util.UUID

data class UserChatsDTO(
    val roomId: String,
    val receiverId: String,
    val userName: String,
    val userImage: String?,
    val lastMessage: LastMessage,
    val status: String = "ACCEPTED",  // PENDING, ACCEPTED, REJECTED
    val initiatedByUid: String? = null  // Who sent the connection request
)

data class LastMessage(
    val lastMessage: String,
    val timeStamp: Long,
    val unreadCount: Int,
    val isRead: Boolean,
    val lastMessageBy: Boolean
)

data class ChatMessageDTO(
    val messageId: UUID,
    val roomId: String = "",
    val senderId: String,
    val text: String,
    val attachmentUrl: String?,
    val timestamp: Long,
    val read: Boolean
)

data class MessagesReadReceipt(
    val roomId: String,
    val readerId: String,
    val senderId: String,
    val messageIds: List<String>
)

data class MessagesReadEvent(
    val receipts: List<MessagesReadReceipt>
)

data class MarkReadRequest(
    val messageIds: List<String>? = null
)

/**
 * DTO for chat room status response
 */
data class ChatRoomStatusDTO(
    val roomId: String,
    val status: String,
    val initiatedByUid: String? = null
)
