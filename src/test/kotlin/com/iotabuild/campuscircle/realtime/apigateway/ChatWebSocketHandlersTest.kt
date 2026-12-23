package com.iotabuild.campuscircle.realtime.apigateway

import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketEvent
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.registerKotlinModule
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.ChatFeature.Models.ChatMessageEntity
import com.iotabuild.campuscircle.ChatFeature.Models.ChatParticipantEntity
import com.iotabuild.campuscircle.ChatFeature.Models.ChatRoomEntity
import com.iotabuild.campuscircle.ChatFeature.Models.MessagesReadReceipt
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatParticipantRepository
import com.iotabuild.campuscircle.ChatFeature.Service.ChatService
import com.iotabuild.campuscircle.Notification.pushNotiification.FirebasePushNotificationService
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.mockito.Mockito.verify
import org.mockito.Mockito.never
import software.amazon.awssdk.services.apigatewaymanagementapi.ApiGatewayManagementApiClient
import software.amazon.awssdk.services.apigatewaymanagementapi.model.GoneException
import software.amazon.awssdk.services.apigatewaymanagementapi.model.PostToConnectionRequest
import software.amazon.awssdk.services.apigatewaymanagementapi.model.PostToConnectionResponse
import java.time.LocalDateTime
import java.util.UUID

class ChatWebSocketHandlersTest {

    private val objectMapper = ObjectMapper().registerKotlinModule()

    private class FakeConnectionRepository : ConnectionRepository {
        val connToUser = mutableMapOf<String, String>()
        override fun putConnection(connectionId: String, userId: String, ttlSeconds: Long) {
            connToUser[connectionId] = userId
        }
        override fun deleteConnection(connectionId: String) {
            connToUser.remove(connectionId)
        }
        override fun getUserIdByConnectionId(connectionId: String): String? = connToUser[connectionId]
        override fun getConnectionsByUserId(userId: String): List<String> =
            connToUser.filterValues { it == userId }.keys.toList()
    }

    private fun wsEvent(
        connectionId: String = "conn-1",
        routeKey: String = "\$default",
        body: String? = null,
        queryToken: String? = null,
        authHeader: String? = null
    ): APIGatewayV2WebSocketEvent = APIGatewayV2WebSocketEvent().apply {
        requestContext = APIGatewayV2WebSocketEvent.RequestContext().apply {
            this.connectionId = connectionId
            this.routeKey = routeKey
        }
        this.body = body
        if (queryToken != null) {
            queryStringParameters = mapOf("token" to queryToken)
        }
        if (authHeader != null) {
            headers = mapOf("Authorization" to authHeader)
        }
    }

    @Test
    fun `connect rejects missing token`() {
        val repo = FakeConnectionRepository()
        val handler = ChatConnectHandler(
            connectionRepositoryProvider = { repo },
            firebaseAuthProvider = { mock(FirebaseAuth::class.java) },
            userRepositoryProvider = { mock(UserRepository::class.java) }
        )

        val res = handler.handleRequest(wsEvent(routeKey = "\$connect"), null)
        assertEquals(401, res.statusCode)
        assertTrue(repo.connToUser.isEmpty())
    }

    @Test
    fun `connect rejects unmapped user`() {
        val repo = FakeConnectionRepository()
        val auth = mock(FirebaseAuth::class.java)
        val token = mock(FirebaseToken::class.java)
        `when`(token.uid).thenReturn("uid-unknown")
        `when`(auth.verifyIdToken("valid-jwt")).thenReturn(token)

        val userRepo = mock(UserRepository::class.java)
        `when`(userRepo.existsById("uid-unknown")).thenReturn(false)

        val handler = ChatConnectHandler(
            connectionRepositoryProvider = { repo },
            firebaseAuthProvider = { auth },
            userRepositoryProvider = { userRepo }
        )

        val res = handler.handleRequest(wsEvent(routeKey = "\$connect", queryToken = "valid-jwt"), null)
        assertEquals(403, res.statusCode)
        assertTrue(repo.connToUser.isEmpty())
    }

    @Test
    fun `connect registers valid user via Authorization header`() {
        val repo = FakeConnectionRepository()
        val auth = mock(FirebaseAuth::class.java)
        val token = mock(FirebaseToken::class.java)
        `when`(token.uid).thenReturn("uid-1")
        `when`(auth.verifyIdToken("valid-jwt")).thenReturn(token)

        val userRepo = mock(UserRepository::class.java)
        `when`(userRepo.existsById("uid-1")).thenReturn(true)

        val handler = ChatConnectHandler(
            connectionRepositoryProvider = { repo },
            firebaseAuthProvider = { auth },
            userRepositoryProvider = { userRepo }
        )

        val res = handler.handleRequest(wsEvent(routeKey = "\$connect", authHeader = "Bearer valid-jwt"), null)
        assertEquals(200, res.statusCode)
        assertEquals("uid-1", repo.getUserIdByConnectionId("conn-1"))
    }

    @Test
    fun `disconnect deletes connection idempotently`() {
        val repo = FakeConnectionRepository().apply { putConnection("conn-1", "uid-1") }
        val handler = ChatDisconnectHandler(connectionRepositoryProvider = { repo })

        assertEquals(200, handler.handleRequest(wsEvent(routeKey = "\$disconnect"), null).statusCode)
        assertEquals(null, repo.getUserIdByConnectionId("conn-1"))
        assertEquals(200, handler.handleRequest(wsEvent(routeKey = "\$disconnect"), null).statusCode)
    }

    @Test
    fun `sendMessage persists and delivers to recipient and acks sender`() {
        val repo = FakeConnectionRepository().apply {
            putConnection("conn-sender", "uid-sender")
            putConnection("conn-recipient", "uid-recipient")
        }
        val mgmt = mock(ApiGatewayManagementApiClient::class.java)
        `when`(mgmt.postToConnection(org.mockito.ArgumentMatchers.any(PostToConnectionRequest::class.java)))
            .thenReturn(PostToConnectionResponse.builder().build())

        val publisher = ApiGatewaySocketPublisher(repo, objectMapper, mgmt)
        val chatService = mock(ChatService::class.java)
        val participantRepo = mock(ChatParticipantRepository::class.java)
        val pushService = mock(FirebasePushNotificationService::class.java)

        val roomId = UUID.randomUUID()
        val msgId = UUID.randomUUID()
        val room = ChatRoomEntity(id = roomId)
        val sender = UserEntity(uid = "uid-sender", name = "Sender")
        val recipient = UserEntity(uid = "uid-recipient", name = "Recipient")
        val savedMsg = ChatMessageEntity(
            id = msgId,
            room = room,
            sender = sender,
            text = "Hello",
            createdAt = LocalDateTime.now(),
            isRead = false
        )

        `when`(chatService.saveMessage(msgId, roomId.toString(), "uid-sender", "Hello", null))
            .thenReturn(savedMsg)
        `when`(participantRepo.findByRoomId(roomId)).thenReturn(
            listOf(
                ChatParticipantEntity(room = room, user = sender),
                ChatParticipantEntity(room = room, user = recipient)
            )
        )

        val handler = ChatEventHandler(
            connectionRepositoryProvider = { repo },
            publisherProvider = { publisher },
            chatServiceProvider = { chatService },
            participantRepositoryProvider = { participantRepo },
            pushNotificationServiceProvider = { pushService },
            objectMapperProvider = { objectMapper }
        )

        val body = """
            {
              "action": "sendMessage",
              "eventType": "CHAT_MESSAGE",
              "payload": {
                "messageId": "$msgId",
                "roomId": "$roomId",
                "recipientId": "uid-recipient",
                "text": "Hello"
              }
            }
        """.trimIndent()

        val res = handler.handleRequest(wsEvent(connectionId = "conn-sender", routeKey = "sendMessage", body = body), null)
        assertEquals(200, res.statusCode)
        verify(mgmt, org.mockito.Mockito.times(2))
            .postToConnection(org.mockito.ArgumentMatchers.any(PostToConnectionRequest::class.java))
    }

    @Test
    fun `publisher removes stale connection on GoneException`() {
        val repo = FakeConnectionRepository().apply {
            putConnection("conn-stale", "uid-1")
            putConnection("conn-live", "uid-1")
        }
        val mgmt = mock(ApiGatewayManagementApiClient::class.java)
        `when`(mgmt.postToConnection(org.mockito.ArgumentMatchers.any(PostToConnectionRequest::class.java)))
            .thenAnswer { invocation ->
                val req = invocation.getArgument<PostToConnectionRequest>(0)
                if (req.connectionId() == "conn-stale") {
                    throw GoneException.builder().message("Gone").build()
                }
                PostToConnectionResponse.builder().build()
            }

        val publisher = ApiGatewaySocketPublisher(repo, objectMapper, mgmt)
        assertFalse(publisher.postToConnection("conn-stale", "{}"))
        assertTrue(publisher.postToConnection("conn-live", "{}"))
        assertEquals(listOf("conn-live"), repo.getConnectionsByUserId("uid-1"))
    }
}
