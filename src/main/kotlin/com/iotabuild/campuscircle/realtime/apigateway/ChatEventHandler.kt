package com.iotabuild.campuscircle.realtime.apigateway

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketEvent
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketResponse
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatParticipantRepository
import com.iotabuild.campuscircle.ChatFeature.Service.ChatService
import com.iotabuild.campuscircle.Notification.pushNotiification.FirebasePushNotificationService
import com.iotabuild.campuscircle.realtime.model.ChatMessageCreatedPayload
import com.iotabuild.campuscircle.realtime.model.ChatMessagePayload
import com.iotabuild.campuscircle.realtime.model.EmptyPayload
import com.iotabuild.campuscircle.realtime.model.MessageSentPayload
import com.iotabuild.campuscircle.realtime.model.MessagesReadPayload
import com.iotabuild.campuscircle.realtime.model.SocketEvent
import com.iotabuild.campuscircle.realtime.model.SocketEventType
import com.iotabuild.campuscircle.realtime.model.TypingPayload
import org.slf4j.LoggerFactory
import org.springframework.security.access.AccessDeniedException
import java.time.ZoneId
import java.util.UUID

class ChatEventHandler(
    private val connectionRepositoryProvider: () -> ConnectionRepository = { defaultConnectionRepository },
    private val publisherProvider: () -> ApiGatewaySocketPublisher = { defaultPublisher },
    private val chatServiceProvider: () -> ChatService = { WebSocketSpringContext.getBean() },
    private val participantRepositoryProvider: () -> ChatParticipantRepository = { WebSocketSpringContext.getBean() },
    private val pushNotificationServiceProvider: () -> FirebasePushNotificationService = { WebSocketSpringContext.getBean() },
    private val objectMapperProvider: () -> ObjectMapper = { WebSocketSpringContext.getBean() }
) : RequestHandler<APIGatewayV2WebSocketEvent, APIGatewayV2WebSocketResponse> {

    private val log = LoggerFactory.getLogger(ChatEventHandler::class.java)

    override fun handleRequest(
        event: APIGatewayV2WebSocketEvent,
        context: Context?
    ): APIGatewayV2WebSocketResponse {
        val connectionId = event.requestContext?.connectionId
            ?: return response(400, "Missing connectionId")

        val senderUid = connectionRepositoryProvider().getUserIdByConnectionId(connectionId)
        if (senderUid.isNullOrBlank()) {
            log.warn("Unauthenticated WebSocket event rejected connectionId={}", connectionId)
            return response(401, "Unauthorized")
        }

        val rawBody = event.body
        if (rawBody.isNullOrBlank()) {
            return response(400, "Empty payload")
        }

        val mapper = objectMapperProvider()
        val rootNode = try {
            mapper.readTree(rawBody)
        } catch (ex: Exception) {
            log.warn("Malformed JSON in WebSocket event connectionId={}", connectionId)
            return response(400, "Invalid JSON")
        }

        val routeKey = event.requestContext?.routeKey ?: "\$default"
        val action = rootNode.get("action")?.asText()
        val eventTypeName = rootNode.get("eventType")?.asText()
        val payloadNode = rootNode.get("payload") ?: rootNode

        return when {
            routeKey == "sendMessage" || action == "sendMessage" ->
                handleSendMessage(connectionId, senderUid, payloadNode, mapper)
            routeKey == "typing" || action == "typing" ->
                handleTyping(senderUid, payloadNode, mapper)
            routeKey == "markRead" || action == "markRead" ->
                handleMarkRead(senderUid, payloadNode, mapper)
            eventTypeName == SocketEventType.PING.name || action == "ping" ->
                handlePing(connectionId)
            else -> {
                log.warn("Unsupported WebSocket route={} action={} connectionId={}", routeKey, action, connectionId)
                response(400, "Unsupported action")
            }
        }
    }

    private fun handleSendMessage(
        connectionId: String,
        senderUid: String,
        payloadNode: JsonNode,
        mapper: ObjectMapper
    ): APIGatewayV2WebSocketResponse {
        val payload = try {
            mapper.treeToValue(payloadNode, ChatMessagePayload::class.java)
        } catch (ex: Exception) {
            return response(400, "Invalid sendMessage payload")
        }

        val saved = try {
            chatServiceProvider().saveMessage(
                messageId = payload.messageId,
                roomIdString = payload.roomId,
                senderId = senderUid,
                text = payload.text ?: "",
                attachmentUrl = payload.attachmentUrl
            )
        } catch (ex: AccessDeniedException) {
            return response(403, "Forbidden")
        } catch (ex: IllegalArgumentException) {
            return response(400, ex.message ?: "Bad request")
        } catch (ex: IllegalStateException) {
            return response(409, ex.message ?: "Conflict")
        }

        val timestamp = saved.createdAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val broadcastEvent = SocketEvent(
            eventType = SocketEventType.CHAT_MESSAGE,
            payload = ChatMessageCreatedPayload(
                messageId = saved.id.toString(),
                roomId = payload.roomId,
                senderUid = senderUid,
                text = saved.text,
                attachmentUrl = saved.attachmentUrl,
                timestamp = timestamp,
                read = saved.isRead
            )
        )

        val publisher = publisherProvider()
        val otherRecipients = participantRepositoryProvider()
            .findByRoomId(saved.room.id)
            .map { it.user.uid }
            .filter { it != senderUid }

        for (recipientUid in otherRecipients) {
            publisher.sendToUser(recipientUid, broadcastEvent)
            runCatching {
                pushNotificationServiceProvider().sendChatDataMessage(
                    recipientUid = recipientUid,
                    messageId = saved.id.toString(),
                    roomId = payload.roomId
                )
            }.onFailure { ex ->
                log.warn("FCM chat data push failed for roomId={}: {}", payload.roomId, ex.message)
            }
        }

        publisher.sendToConnection(
            connectionId,
            SocketEvent(
                eventType = SocketEventType.MESSAGE_SENT,
                payload = MessageSentPayload(
                    localId = "",
                    messageId = saved.id.toString()
                )
            )
        )

        return response(200, "OK")
    }

    private fun handleTyping(
        senderUid: String,
        payloadNode: JsonNode,
        mapper: ObjectMapper
    ): APIGatewayV2WebSocketResponse {
        val payload = try {
            mapper.treeToValue(payloadNode, TypingPayload::class.java)
        } catch (ex: Exception) {
            return response(400, "Invalid typing payload")
        }

        if (payload.roomId.isBlank() || !chatServiceProvider().isParticipant(payload.roomId, senderUid)) {
            return response(403, "Forbidden")
        }

        val roomUuid = UUID.fromString(payload.roomId)
        val otherRecipients = participantRepositoryProvider()
            .findByRoomId(roomUuid)
            .map { it.user.uid }
            .filter { it != senderUid }

        val publisher = publisherProvider()
        val typingEvent = SocketEvent(
            eventType = SocketEventType.USER_TYPING,
            payload = TypingPayload(
                roomId = payload.roomId,
                recipientId = senderUid,
                typing = payload.typing
            )
        )
        for (recipientUid in otherRecipients) {
            publisher.sendToUser(recipientUid, typingEvent)
        }
        return response(200, "OK")
    }

    private fun handleMarkRead(
        senderUid: String,
        payloadNode: JsonNode,
        mapper: ObjectMapper
    ): APIGatewayV2WebSocketResponse {
        val payload = try {
            mapper.treeToValue(payloadNode, MessagesReadPayload::class.java)
        } catch (ex: Exception) {
            return response(400, "Invalid markRead payload")
        }

        if (payload.roomId.isBlank()) {
            return response(400, "Missing roomId")
        }

        val receipts = try {
            chatServiceProvider().markMessagesAsRead(
                roomIdString = payload.roomId,
                userId = senderUid,
                messageIdStrings = payload.messageIds
            )
        } catch (ex: AccessDeniedException) {
            return response(403, "Forbidden")
        } catch (ex: IllegalArgumentException) {
            return response(400, ex.message ?: "Bad request")
        }

        val publisher = publisherProvider()
        for (receipt in receipts) {
            publisher.sendToUser(
                receipt.senderId,
                SocketEvent(
                    eventType = SocketEventType.MESSAGES_READ,
                    payload = MessagesReadPayload(
                        roomId = receipt.roomId,
                        readerId = receipt.readerId,
                        messageIds = receipt.messageIds
                    )
                )
            )
        }
        return response(200, "OK")
    }

    private fun handlePing(connectionId: String): APIGatewayV2WebSocketResponse {
        publisherProvider().sendToConnection(
            connectionId,
            SocketEvent(
                eventType = SocketEventType.PONG,
                payload = EmptyPayload()
            )
        )
        return response(200, "OK")
    }

    private fun response(statusCode: Int, body: String): APIGatewayV2WebSocketResponse =
        APIGatewayV2WebSocketResponse().apply {
            this.statusCode = statusCode
            this.body = body
        }

    companion object {
        private val defaultConnectionRepository by lazy { DynamoDbConnectionRepository() }
        private val defaultPublisher by lazy {
            ApiGatewaySocketPublisher(
                connectionRepository = defaultConnectionRepository,
                objectMapper = WebSocketSpringContext.getBean()
            )
        }
    }
}
