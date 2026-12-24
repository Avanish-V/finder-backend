package com.iotabuild.campuscircle.ChatFeature.Service

import com.iotabuild.campuscircle.ChatFeature.Models.*
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatMessageRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatParticipantRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatRoomRepository
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.slf4j.LoggerFactory
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.PageRequest
import org.springframework.security.access.AccessDeniedException
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

@Service
class ChatService(
    private val chatRoomRepository: ChatRoomRepository,
    private val chatParticipantRepository: ChatParticipantRepository,
    private val chatMessageRepository: ChatMessageRepository,
    private val userRepository: UserRepository,
    private val eventPublisher: ApplicationEventPublisher
) {

    private val log = LoggerFactory.getLogger(ChatService::class.java)

    private fun LocalDateTime.toEpochMilli(): Long {
        return this.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    @Transactional(readOnly = true)
    fun getChats(userId: String): List<UserChatsDTO> {
        val userParticipants = chatParticipantRepository.findByUserUid(userId)
        val chatList = mutableListOf<UserChatsDTO>()

        for (participant in userParticipants) {
            val room = participant.room
            val allRoomParticipants = chatParticipantRepository.findByRoomId(room.id)
            val recipientParticipant = allRoomParticipants.firstOrNull { it.user.uid != userId } ?: continue

            val lastMessageEntity = chatMessageRepository.findFirstByRoomIdOrderByCreatedAtDesc(room.id)
            val unreadCount = chatMessageRepository.countByRoomIdAndSenderUidNotAndIsReadFalse(room.id, userId)

            val lastMsgText = lastMessageEntity?.text ?: ""
            val lastMsgTime = lastMessageEntity?.createdAt?.toEpochMilli() ?: room.createdAt.toEpochMilli()
            val isRead = lastMessageEntity?.isRead ?: false
            val lastMsgBy = lastMessageEntity?.sender?.uid == userId

            chatList.add(
                UserChatsDTO(
                    roomId = room.id.toString(),
                    receiverId = recipientParticipant.user.uid,
                    userName = recipientParticipant.user.name,
                    userImage = recipientParticipant.user.image,
                    lastMessage = LastMessage(
                        lastMessage = lastMsgText,
                        timeStamp = lastMsgTime,
                        unreadCount = unreadCount,
                        isRead = isRead,
                        lastMessageBy = lastMsgBy
                    ),
                    status = room.status,  // Include room status
                    initiatedByUid = room.initiatedByUid  // Include who initiated
                )
            )
        }

        return chatList.sortedByDescending { it.lastMessage.timeStamp }
    }

    @Transactional
    fun fetchOrCreatePrivateRoom(senderId: String, recipientId: String): String {
        val existingRoom = chatParticipantRepository.findCommonRoom(senderId, recipientId)
        if (existingRoom != null) {
            return existingRoom.id.toString()
        }

        // DEPRECATED: This method creates ACCEPTED rooms directly
        // New flow: Use swipe-match action "CONNECT" to create PENDING rooms
        // This is kept for backward compatibility with direct messaging
        val newRoom = chatRoomRepository.save(
            ChatRoomEntity(
                status = "ACCEPTED",  // Direct chat creation (legacy)
                initiatedByUid = senderId,
                updatedAt = LocalDateTime.now()
            )
        )

        val sender = userRepository.findById(senderId)
            .orElseThrow { IllegalArgumentException("Sender not found with ID: $senderId") }
        val recipient = userRepository.findById(recipientId)
            .orElseThrow { IllegalArgumentException("Recipient not found with ID: $recipientId") }

        // Create participants
        chatParticipantRepository.save(ChatParticipantEntity(room = newRoom, user = sender))
        chatParticipantRepository.save(ChatParticipantEntity(room = newRoom, user = recipient))

        return newRoom.id.toString()
    }

    /**
     * Validates that [userId] is a participant in the given room.
     *
     * Uses SUPPORTS propagation so this method always joins the caller's existing transaction
     * (read-write or read-only) rather than forcing a new read-only transaction.
     * Forcing readOnly=true from within a write transaction causes the connection to be
     * marked rollback-only, producing UnexpectedRollbackException.
     */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.SUPPORTS)
    fun isParticipant(roomIdString: String, userId: String): Boolean {
        val roomId = try {
            UUID.fromString(roomIdString)
        } catch (e: IllegalArgumentException) {
            return false
        }
        return chatParticipantRepository.findByRoomIdAndUserUid(roomId, userId) != null
    }

    /**
     * Returns paginated messages for [roomIdString].
     * [requestingUserId] must be a participant in the room; throws [AccessDeniedException] otherwise.
     */
    @Transactional(readOnly = true)
    fun getMessages(roomIdString: String, requestingUserId: String, page: Int, size: Int): List<ChatMessageDTO> {
        if (!isParticipant(roomIdString, requestingUserId)) {
            throw AccessDeniedException("User is not a participant in room: $roomIdString")
        }
        val roomId = UUID.fromString(roomIdString)
        val pageable = PageRequest.of(page, size)
        val messages = chatMessageRepository.findByRoomIdOrderByCreatedAtDesc(roomId, pageable)

        return messages.map {
            ChatMessageDTO(
                messageId = it.id,
                senderId = it.sender.uid,
                text = it.text,
                attachmentUrl = it.attachmentUrl,
                timestamp = it.createdAt.toEpochMilli(),
                read = it.isRead
            )
        }
    }

    @Transactional
    fun saveMessage(messageId: UUID, roomIdString: String, senderId: String, text: String, attachmentUrl: String?): ChatMessageEntity {
        // Prevent users from posting to rooms they are not a member of
        if (!isParticipant(roomIdString, senderId)) {
            throw AccessDeniedException("User is not a participant in room: $roomIdString")
        }

        if (text.isBlank() && attachmentUrl.isNullOrBlank()) {
            throw IllegalArgumentException("Message text or attachmentUrl is required")
        }
        if (text.length > 5000) {
            throw IllegalArgumentException("Message text exceeds maximum length of 5000 characters")
        }

        val roomId = UUID.fromString(roomIdString)

        // Idempotency: if this client-generated messageId was already persisted, return it safely
        val existing = chatMessageRepository.findById(messageId).orElse(null)
        if (existing != null) {
            if (existing.room.id != roomId || existing.sender.uid != senderId) {
                throw AccessDeniedException("Message ID conflict for room: $roomIdString")
            }
            return existing
        }

        val room = chatRoomRepository.findById(roomId)
            .orElseThrow { IllegalArgumentException("Room not found: $roomId") }

        // Block messaging if room is PENDING and user is NOT the initiator
        if (room.status == "PENDING" && room.initiatedByUid != senderId) {
            throw IllegalStateException("Cannot send messages in PENDING room. Please accept the connection request first.")
        }

        val sender = userRepository.findById(senderId)
            .orElseThrow { IllegalArgumentException("Sender not found: $senderId") }

        val message = ChatMessageEntity(
            id = messageId,
            room = room,
            sender = sender,
            text = text,
            attachmentUrl = attachmentUrl,
            createdAt = LocalDateTime.now(),
            isRead = false
        )

        return chatMessageRepository.save(message)
    }

    @Transactional
    fun markMessagesAsRead(
        roomIdString: String,
        userId: String,
        messageIdStrings: List<String> = emptyList()
    ): List<MessagesReadReceipt> {
        val roomId = try {
            UUID.fromString(roomIdString)
        } catch (e: IllegalArgumentException) {
            log.warn("Invalid room ID format: {}", roomIdString)
            throw IllegalArgumentException("Invalid room ID format: $roomIdString")
        }

        // Prevent users from marking messages in rooms they do not participate in
        if (!isParticipant(roomIdString, userId)) {
            log.warn("User {} is not a participant in room {}", userId, roomIdString)
            throw AccessDeniedException("User is not a participant in room: $roomIdString")
        }

        val validMessageUuids = messageIdStrings.mapNotNull {
            try {
                UUID.fromString(it)
            } catch (e: IllegalArgumentException) {
                log.warn("Skipping invalid message ID format: {}", it)
                null
            }
        }

        if (messageIdStrings.isNotEmpty() && validMessageUuids.isEmpty()) {
            log.warn("Provided messageIds were all invalid in room {} for reader {}", roomIdString, userId)
            return emptyList()
        }

        // Query only unread messages where sender != userId
        val unreadMessages = if (validMessageUuids.isNotEmpty()) {
            chatMessageRepository.findUnreadMessageInfoByIds(roomId, userId, validMessageUuids)
        } else {
            chatMessageRepository.findUnreadMessageInfo(roomId, userId)
        }

        // Update participant's lastReadAt
        val participant = chatParticipantRepository.findByRoomIdAndUserUid(roomId, userId)
        if (participant != null) {
            participant.lastReadAt = LocalDateTime.now()
            chatParticipantRepository.save(participant)
        }

        if (unreadMessages.isEmpty()) {
            log.debug("No unread messages found in room {} for reader {}", roomIdString, userId)
            return emptyList()
        }

        val unreadIds = unreadMessages.map { it.id }
        val updatedCount = chatMessageRepository.markMessagesAsReadByIds(unreadIds)
        log.info("Marked {} message(s) as read in room {} by reader {}", updatedCount, roomIdString, userId)

        val receiptsBySender = unreadMessages
            .groupBy { it.senderUid }
            .map { (senderUid, messages) ->
                MessagesReadReceipt(
                    roomId = roomId.toString(),
                    readerId = userId,
                    senderId = senderUid,
                    messageIds = messages.map { it.id.toString() }
                )
            }

        eventPublisher.publishEvent(MessagesReadEvent(receiptsBySender))
        return receiptsBySender
    }

    @Transactional
    fun deleteMessage(messageIdString: String, userId: String) {
        val messageId = UUID.fromString(messageIdString)
        val msg = chatMessageRepository.findById(messageId)
            .orElseThrow { IllegalArgumentException("Message not found: $messageId") }
        if (msg.sender.uid != userId) {
            throw IllegalAccessException("You can only delete your own messages")
        }
        chatMessageRepository.delete(msg)
    }

    @Transactional(readOnly = true)
    fun getMessage(messageId: UUID, requestingUserId: String): ChatMessageDTO {
        val message = chatMessageRepository.findById(messageId)
            .orElseThrow { IllegalArgumentException("Message not found: $messageId") }
        if (!isParticipant(message.room.id.toString(), requestingUserId)) {
            throw AccessDeniedException("User is not a participant in this room")
        }
        return ChatMessageDTO(
            messageId = message.id,
            roomId = message.room.id.toString(),
            senderId = message.sender.uid,
            text = message.text,
            attachmentUrl = message.attachmentUrl,
            timestamp = message.createdAt.toEpochMilli(),
            read = message.isRead
        )
    }

    @Transactional(readOnly = true)
    fun getRecipientId(roomIdString: String, senderId: String): String {
        val roomId = UUID.fromString(roomIdString)
        val participants = chatParticipantRepository.findByRoomId(roomId)
        val recipient = participants.firstOrNull { it.user.uid != senderId }
        return recipient?.user?.uid ?: ""
    }

    /**
     * Gets the status of a chat room
     * @param roomIdString The room ID
     * @param requestingUserId The user requesting the status (must be a participant)
     * @return ChatRoomStatusDTO containing room ID, status, and initiator
     */
    @Transactional(readOnly = true)
    fun getRoomStatus(roomIdString: String, requestingUserId: String): ChatRoomStatusDTO {
        if (!isParticipant(roomIdString, requestingUserId)) {
            throw AccessDeniedException("User is not a participant in room: $roomIdString")
        }
        
        val roomId = try {
            UUID.fromString(roomIdString)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid room ID format: $roomIdString")
        }
        
        val room = chatRoomRepository.findById(roomId)
            .orElseThrow { IllegalArgumentException("Room not found: $roomIdString") }
        
        return ChatRoomStatusDTO(
            roomId = room.id.toString(),
            status = room.status,
            initiatedByUid = room.initiatedByUid
        )
    }
}
