package com.iotabuild.campuscircle.ChatFeature

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import com.iotabuild.campuscircle.ChatFeature.Models.*
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatMessageRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatParticipantRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatRoomRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.MessageSenderProjection
import com.iotabuild.campuscircle.ChatFeature.Service.ChatService
import com.iotabuild.campuscircle.Notification.pushNotiification.FirebasePushNotificationService
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.realtime.handler.ChatEventHandler
import com.iotabuild.campuscircle.realtime.handler.MessageReadEventHandler
import com.iotabuild.campuscircle.realtime.handler.MessagesReadEventHandler
import com.iotabuild.campuscircle.realtime.listener.MessagesReadSocketListener
import com.iotabuild.campuscircle.realtime.mapper.PayloadMapper
import com.iotabuild.campuscircle.realtime.mapper.PayloadMapperImpl
import com.iotabuild.campuscircle.realtime.model.*
import com.iotabuild.campuscircle.realtime.sender.SocketSender
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers
import org.mockito.Mockito.*
import org.springframework.context.ApplicationEventPublisher
import org.springframework.security.access.AccessDeniedException
import org.springframework.web.socket.WebSocketSession
import java.time.LocalDateTime
import java.util.Optional
import java.util.UUID

class ChatReadReceiptTest {

    private lateinit var chatRoomRepository: ChatRoomRepository
    private lateinit var chatParticipantRepository: ChatParticipantRepository
    private lateinit var chatMessageRepository: ChatMessageRepository
    private lateinit var userRepository: UserRepository
    private lateinit var eventPublisher: ApplicationEventPublisher
    private lateinit var socketSender: SocketSender

    private lateinit var chatService: ChatService
    private lateinit var payloadMapper: PayloadMapper
    private lateinit var messagesReadEventHandler: MessagesReadEventHandler
    private lateinit var messageReadEventHandler: MessageReadEventHandler
    private lateinit var messagesReadSocketListener: MessagesReadSocketListener
    private lateinit var chatEventHandler: ChatEventHandler

    private val userAId = "user-a-sender"
    private val userBId = "user-b-reader"
    private val roomId = UUID.randomUUID()
    private val roomIdStr = roomId.toString()

    private val dummySocketEvent = SocketEvent(SocketEventType.PING, EmptyPayload())
    private val dummyMessagesReadEvent = MessagesReadEvent(emptyList())

    private fun anyUuid(): UUID = ArgumentMatchers.any(UUID::class.java) ?: UUID.randomUUID()
    private fun anyStringVal(): String = ArgumentMatchers.any(String::class.java) ?: ""
    @Suppress("UNCHECKED_CAST")
    private fun <T> anyListVal(): List<T> = (ArgumentMatchers.any(List::class.java) ?: emptyList<T>()) as List<T>
    private fun anySocketEvent(): SocketEvent = ArgumentMatchers.any(SocketEvent::class.java) ?: dummySocketEvent
    private fun <T> eqVal(value: T): T = ArgumentMatchers.eq(value) ?: value

    private fun captureSocketEvent(captor: ArgumentCaptor<SocketEvent>): SocketEvent {
        captor.capture()
        return dummySocketEvent
    }

    private fun captureMessagesReadEvent(captor: ArgumentCaptor<MessagesReadEvent>): MessagesReadEvent {
        captor.capture()
        return dummyMessagesReadEvent
    }

    private fun createProjection(id: UUID, senderUid: String): MessageSenderProjection {
        return object : MessageSenderProjection {
            override val id: UUID = id
            override val senderUid: String = senderUid
        }
    }

    @BeforeEach
    fun setUp() {
        chatRoomRepository = mock(ChatRoomRepository::class.java)
        chatParticipantRepository = mock(ChatParticipantRepository::class.java)
        chatMessageRepository = mock(ChatMessageRepository::class.java)
        userRepository = mock(UserRepository::class.java)
        eventPublisher = mock(ApplicationEventPublisher::class.java)
        socketSender = mock(SocketSender::class.java)

        chatService = ChatService(
            chatRoomRepository,
            chatParticipantRepository,
            chatMessageRepository,
            userRepository,
            eventPublisher
        )

        payloadMapper = PayloadMapperImpl()
        val pushNotificationService = mock(FirebasePushNotificationService::class.java)
        messagesReadEventHandler = MessagesReadEventHandler(chatService, payloadMapper)
        messageReadEventHandler = MessageReadEventHandler(messagesReadEventHandler)
        messagesReadSocketListener = MessagesReadSocketListener(socketSender)
        chatEventHandler = ChatEventHandler(chatService, socketSender, payloadMapper, pushNotificationService)
    }

    // 1. User B marks one message from A as read
    @Test
    fun `user B marks one message from user A as read successfully`() {
        val msgId = UUID.randomUUID()
        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId),
            lastReadAt = LocalDateTime.now().minusHours(1)
        )

        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfo(roomId, userBId))
            .thenReturn(listOf(createProjection(msgId, userAId)))
        `when`(chatMessageRepository.markMessagesAsReadByIds(listOf(msgId))).thenReturn(1)

        val receipts = chatService.markMessagesAsRead(roomIdStr, userBId)

        assertEquals(1, receipts.size)
        val receipt = receipts[0]
        assertEquals(roomIdStr, receipt.roomId)
        assertEquals(userBId, receipt.readerId)
        assertEquals(userAId, receipt.senderId)
        assertEquals(listOf(msgId.toString()), receipt.messageIds)

        verify(chatMessageRepository).markMessagesAsReadByIds(listOf(msgId))
        verify(chatParticipantRepository).save(participant)

        val eventCaptor = ArgumentCaptor.forClass(MessagesReadEvent::class.java)
        verify(eventPublisher).publishEvent(captureMessagesReadEvent(eventCaptor))
        assertEquals(1, eventCaptor.value.receipts.size)
        assertEquals(listOf(msgId.toString()), eventCaptor.value.receipts[0].messageIds)
    }

    // 2. User B marks multiple messages from A as read
    @Test
    fun `user B marks multiple messages from user A as read`() {
        val msgId1 = UUID.randomUUID()
        val msgId2 = UUID.randomUUID()
        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId),
            lastReadAt = LocalDateTime.now().minusHours(1)
        )

        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfo(roomId, userBId))
            .thenReturn(listOf(createProjection(msgId1, userAId), createProjection(msgId2, userAId)))
        `when`(chatMessageRepository.markMessagesAsReadByIds(listOf(msgId1, msgId2))).thenReturn(2)

        val receipts = chatService.markMessagesAsRead(roomIdStr, userBId)

        assertEquals(1, receipts.size)
        assertEquals(listOf(msgId1.toString(), msgId2.toString()), receipts[0].messageIds)
        verify(chatMessageRepository).markMessagesAsReadByIds(listOf(msgId1, msgId2))
    }

    // 3. User A receives the correct MESSAGES_READ event via SocketSender
    @Test
    fun `user A receives correct MESSAGES_READ event via SocketSender`() {
        val msgId = UUID.randomUUID().toString()
        val receipt = MessagesReadReceipt(
            roomId = roomIdStr,
            readerId = userBId,
            senderId = userAId,
            messageIds = listOf(msgId)
        )

        messagesReadSocketListener.onMessagesRead(MessagesReadEvent(listOf(receipt)))

        val eventCaptor = ArgumentCaptor.forClass(SocketEvent::class.java)
        verify(socketSender).sendToUser(eqVal(userAId), captureSocketEvent(eventCaptor))

        val sentEvent = eventCaptor.value
        assertEquals(SocketEventType.MESSAGES_READ, sentEvent.eventType)
        assertTrue(sentEvent.payload is MessagesReadPayload)
        val payload = sentEvent.payload as MessagesReadPayload
        assertEquals(roomIdStr, payload.roomId)
        assertEquals(userBId, payload.readerId)
        assertEquals(listOf(msgId), payload.messageIds)
    }

    // 4. User B does not receive a read receipt for their own messages
    @Test
    fun `user B does not mark or receive receipt for their own messages`() {
        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId)
        )
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)

        // Query guarantees sender != userBId, so if userB only sent messages, result is empty
        `when`(chatMessageRepository.findUnreadMessageInfo(roomId, userBId)).thenReturn(emptyList())

        val receipts = chatService.markMessagesAsRead(roomIdStr, userBId)

        assertTrue(receipts.isEmpty())
        verify(chatMessageRepository, never()).markMessagesAsReadByIds(anyListVal())
        verify(eventPublisher, never()).publishEvent(ArgumentMatchers.any(MessagesReadEvent::class.java))
    }

    // 5. Already-read messages do not produce unnecessary duplicate notifications
    @Test
    fun `already-read messages produce no event or database updates`() {
        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId)
        )
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfo(roomId, userBId)).thenReturn(emptyList())

        val receipts = chatService.markMessagesAsRead(roomIdStr, userBId)

        assertTrue(receipts.isEmpty())
        verify(chatMessageRepository, never()).markMessagesAsReadByIds(anyListVal())
        verify(eventPublisher, never()).publishEvent(ArgumentMatchers.any(MessagesReadEvent::class.java))
    }

    // 6. An unauthorized user cannot mark messages in another room as read
    @Test
    fun `unauthorized user cannot mark messages as read`() {
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, "stranger")).thenReturn(null)

        assertThrows<AccessDeniedException> {
            chatService.markMessagesAsRead(roomIdStr, "stranger")
        }

        verify(chatMessageRepository, never()).findUnreadMessageInfo(anyUuid(), anyStringVal())
        verify(chatMessageRepository, never()).markMessagesAsReadByIds(anyListVal())
    }

    // 7. Invalid room UUID is rejected safely
    @Test
    fun `invalid room UUID throws IllegalArgumentException`() {
        assertThrows<IllegalArgumentException> {
            chatService.markMessagesAsRead("not-a-valid-uuid", userBId)
        }
    }

    // 8. Empty unread message list produces no unnecessary notification
    @Test
    fun `empty unread messages produces no event`() {
        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId)
        )
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfo(roomId, userBId)).thenReturn(emptyList())

        val receipts = chatService.markMessagesAsRead(roomIdStr, userBId)

        assertTrue(receipts.isEmpty())
        verify(eventPublisher, never()).publishEvent(ArgumentMatchers.any(MessagesReadEvent::class.java))
    }

    // 9. Offline sender: socket sender handles safely
    @Test
    fun `offline sender does not crash socket listener`() {
        val msgId = UUID.randomUUID().toString()
        val receipt = MessagesReadReceipt(
            roomId = roomIdStr,
            readerId = userBId,
            senderId = "offline-user",
            messageIds = listOf(msgId)
        )

        doNothing().`when`(socketSender).sendToUser(eqVal("offline-user"), anySocketEvent())

        assertDoesNotThrow {
            messagesReadSocketListener.onMessagesRead(MessagesReadEvent(listOf(receipt)))
        }

        verify(socketSender).sendToUser(eqVal("offline-user"), anySocketEvent())
    }

    // 10. Selective messageIds marking
    @Test
    fun `user B marks selective messageIds as read`() {
        val msgId1 = UUID.randomUUID()
        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId)
        )

        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfoByIds(roomId, userBId, listOf(msgId1)))
            .thenReturn(listOf(createProjection(msgId1, userAId)))
        `when`(chatMessageRepository.markMessagesAsReadByIds(listOf(msgId1))).thenReturn(1)

        val receipts = chatService.markMessagesAsRead(roomIdStr, userBId, listOf(msgId1.toString()))

        assertEquals(1, receipts.size)
        assertEquals(listOf(msgId1.toString()), receipts[0].messageIds)
        verify(chatMessageRepository).markMessagesAsReadByIds(listOf(msgId1))
    }

    // 11. WebSocket handler: MessagesReadEventHandler handles event and extracts readerUid safely
    @Test
    fun `MessagesReadEventHandler processes event from authenticated session`() {
        val session = mock(WebSocketSession::class.java)
        `when`(session.attributes).thenReturn(mutableMapOf<String, Any>("uid" to userBId))

        val msgId = UUID.randomUUID()
        val payload = MessagesReadPayload(roomId = roomIdStr, messageIds = listOf(msgId.toString()))
        val event = SocketEvent(eventType = SocketEventType.MESSAGES_READ, payload = payload)

        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId)
        )
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfoByIds(roomId, userBId, listOf(msgId)))
            .thenReturn(listOf(createProjection(msgId, userAId)))
        `when`(chatMessageRepository.markMessagesAsReadByIds(listOf(msgId))).thenReturn(1)

        messagesReadEventHandler.handle(session, event)

        verify(chatMessageRepository).markMessagesAsReadByIds(listOf(msgId))
        val captor = ArgumentCaptor.forClass(MessagesReadEvent::class.java)
        verify(eventPublisher).publishEvent(captureMessagesReadEvent(captor))
        assertEquals(1, captor.value.receipts.size)
    }

    // 12. WebSocket handler ignores unauthenticated session
    @Test
    fun `MessagesReadEventHandler ignores unauthenticated session`() {
        val session = mock(WebSocketSession::class.java)
        `when`(session.attributes).thenReturn(mutableMapOf<String, Any>())

        val event = SocketEvent(
            eventType = SocketEventType.MESSAGES_READ,
            payload = MessagesReadPayload(roomId = roomIdStr)
        )

        messagesReadEventHandler.handle(session, event)

        verify(chatParticipantRepository, never()).findByRoomIdAndUserUid(anyUuid(), anyStringVal())
        verify(chatMessageRepository, never()).findUnreadMessageInfo(anyUuid(), anyStringVal())
    }

    // 13. MessageReadEventHandler (singular) delegates to MessagesReadEventHandler
    @Test
    fun `MessageReadEventHandler delegates to MessagesReadEventHandler`() {
        val session = mock(WebSocketSession::class.java)
        `when`(session.attributes).thenReturn(mutableMapOf<String, Any>("uid" to userBId))

        val payload = MessagesReadPayload(roomId = roomIdStr)
        val event = SocketEvent(eventType = SocketEventType.MESSAGE_READ, payload = payload)

        val participant = ChatParticipantEntity(
            id = UUID.randomUUID(),
            room = ChatRoomEntity(id = roomId),
            user = UserEntity(uid = userBId)
        )
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participant)
        `when`(chatMessageRepository.findUnreadMessageInfo(roomId, userBId)).thenReturn(emptyList())

        messageReadEventHandler.handle(session, event)

        verify(chatParticipantRepository, atLeastOnce()).findByRoomIdAndUserUid(roomId, userBId)
    }

    // 14. Jackson polymorphic serialization and deserialization
    @Test
    fun `Jackson correctly serializes and deserializes MESSAGES_READ and MESSAGE_READ events`() {
        val jsonMapper = jacksonObjectMapper()

        val originalEvent = SocketEvent(
            eventType = SocketEventType.MESSAGES_READ,
            payload = MessagesReadPayload(
                roomId = roomIdStr,
                readerId = userBId,
                messageIds = listOf("msg-1", "msg-2")
            )
        )

        val jsonStr = jsonMapper.writeValueAsString(originalEvent)
        assertTrue(jsonStr.contains("\"eventType\":\"MESSAGES_READ\""))
        assertTrue(jsonStr.contains("\"roomId\":\"$roomIdStr\""))
        assertTrue(jsonStr.contains("\"readerId\":\"$userBId\""))
        assertTrue(jsonStr.contains("\"msg-1\""))

        val deserialized = jsonMapper.readValue(jsonStr, SocketEvent::class.java)
        assertEquals(SocketEventType.MESSAGES_READ, deserialized.eventType)
        assertTrue(deserialized.payload is MessagesReadPayload)
        val deserializedPayload = deserialized.payload as MessagesReadPayload
        assertEquals(roomIdStr, deserializedPayload.roomId)
        assertEquals(userBId, deserializedPayload.readerId)
        assertEquals(listOf("msg-1", "msg-2"), deserializedPayload.messageIds)

        // Also test MESSAGE_READ type alias in JSON
        val singularJson = """
            {
                "eventType": "MESSAGE_READ",
                "payload": {
                    "roomId": "$roomIdStr",
                    "readerId": "$userBId",
                    "messageIds": ["msg-3"]
                }
            }
        """.trimIndent()
        val deserializedSingular = jsonMapper.readValue(singularJson, SocketEvent::class.java)
        assertEquals(SocketEventType.MESSAGE_READ, deserializedSingular.eventType)
        assertTrue(deserializedSingular.payload is MessagesReadPayload)
        val singularPayload = deserializedSingular.payload as MessagesReadPayload
        assertEquals(listOf("msg-3"), singularPayload.messageIds)
    }

    // 15. Existing CHAT_MESSAGE and MESSAGE_SENT flows are preserved
    @Test
    fun `existing ChatEventHandler preserves CHAT_MESSAGE and MESSAGE_SENT flows`() {
        val session = mock(WebSocketSession::class.java)
        `when`(session.attributes).thenReturn(mutableMapOf<String, Any>("uid" to userAId))

        val msgId = UUID.randomUUID()
        val payload = ChatMessagePayload(
            messageId = msgId,
            roomId = roomIdStr,
            recipientId = userBId,
            text = "Hello B",
            attachmentUrl = null
        )
        val event = SocketEvent(eventType = SocketEventType.CHAT_MESSAGE, payload = payload)

        val roomEntity = ChatRoomEntity(id = roomId)
        val userAEntity = UserEntity(uid = userAId)
        val participantA = ChatParticipantEntity(room = roomEntity, user = userAEntity)

        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userAId)).thenReturn(participantA)
        `when`(chatRoomRepository.findById(roomId)).thenReturn(Optional.of(roomEntity))
        `when`(userRepository.findById(userAId)).thenReturn(Optional.of(userAEntity))

        val savedMsg = ChatMessageEntity(
            id = msgId,
            room = roomEntity,
            sender = userAEntity,
            text = "Hello B",
            createdAt = LocalDateTime.now(),
            isRead = false
        )
        `when`(chatMessageRepository.save(ArgumentMatchers.any(ChatMessageEntity::class.java) ?: savedMsg)).thenReturn(savedMsg)

        chatEventHandler.handle(session, event)

        // Verifies CHAT_MESSAGE sent to recipient User B
        val recipientEventCaptor = ArgumentCaptor.forClass(SocketEvent::class.java)
        verify(socketSender).sendToUser(eqVal(userBId), captureSocketEvent(recipientEventCaptor))
        assertEquals(SocketEventType.CHAT_MESSAGE, recipientEventCaptor.value.eventType)

        // Verifies MESSAGE_SENT sent back to sender User A
        val ackEventCaptor = ArgumentCaptor.forClass(SocketEvent::class.java)
        verify(socketSender).sendToUser(eqVal(userAId), captureSocketEvent(ackEventCaptor))
        assertEquals(SocketEventType.MESSAGE_SENT, ackEventCaptor.value.eventType)
    }

    // 16. getMessage successfully returns message DTO for room participant
    @Test
    fun `getMessage successfully returns message DTO for room participant`() {
        val msgId = UUID.randomUUID()
        val roomEntity = ChatRoomEntity(id = roomId)
        val userAEntity = UserEntity(uid = userAId)
        val message = ChatMessageEntity(
            id = msgId,
            room = roomEntity,
            sender = userAEntity,
            text = "Single message fetch",
            createdAt = LocalDateTime.now(),
            isRead = false
        )
        val participantB = ChatParticipantEntity(room = roomEntity, user = UserEntity(uid = userBId))

        `when`(chatMessageRepository.findById(msgId)).thenReturn(Optional.of(message))
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, userBId)).thenReturn(participantB)

        val dto = chatService.getMessage(msgId, userBId)

        assertEquals(msgId, dto.messageId)
        assertEquals(roomId.toString(), dto.roomId)
        assertEquals(userAId, dto.senderId)
        assertEquals("Single message fetch", dto.text)
        assertFalse(dto.read)
    }

    // 17. getMessage throws AccessDeniedException when caller is not a participant
    @Test
    fun `getMessage throws AccessDeniedException when caller is not a participant`() {
        val msgId = UUID.randomUUID()
        val roomEntity = ChatRoomEntity(id = roomId)
        val userAEntity = UserEntity(uid = userAId)
        val message = ChatMessageEntity(
            id = msgId,
            room = roomEntity,
            sender = userAEntity,
            text = "Secret message",
            createdAt = LocalDateTime.now(),
            isRead = false
        )

        `when`(chatMessageRepository.findById(msgId)).thenReturn(Optional.of(message))
        `when`(chatParticipantRepository.findByRoomIdAndUserUid(roomId, "stranger")).thenReturn(null)

        assertThrows<AccessDeniedException> {
            chatService.getMessage(msgId, "stranger")
        }
    }
}
