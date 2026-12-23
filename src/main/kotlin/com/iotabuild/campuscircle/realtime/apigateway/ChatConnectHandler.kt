package com.iotabuild.campuscircle.realtime.apigateway

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketEvent
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketResponse
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.slf4j.LoggerFactory

class ChatConnectHandler(
    private val connectionRepositoryProvider: () -> ConnectionRepository = { defaultConnectionRepository },
    private val firebaseAuthProvider: () -> FirebaseAuth = { WebSocketSpringContext.getBean() },
    private val userRepositoryProvider: () -> UserRepository = { WebSocketSpringContext.getBean() }
) : RequestHandler<APIGatewayV2WebSocketEvent, APIGatewayV2WebSocketResponse> {

    private val log = LoggerFactory.getLogger(ChatConnectHandler::class.java)

    override fun handleRequest(
        event: APIGatewayV2WebSocketEvent,
        context: Context?
    ): APIGatewayV2WebSocketResponse {
        val connectionId = event.requestContext?.connectionId
        if (connectionId.isNullOrBlank()) {
            return response(400, "Missing connectionId")
        }

        val token = extractToken(event)
        if (token.isNullOrBlank()) {
            log.warn("WebSocket connect rejected: missing auth token connectionId={}", connectionId)
            return response(401, "Unauthorized")
        }

        val decoded = try {
            firebaseAuthProvider().verifyIdToken(token)
        } catch (ex: FirebaseAuthException) {
            log.warn("WebSocket connect rejected: invalid Firebase token connectionId={}", connectionId)
            return response(401, "Unauthorized")
        } catch (ex: Exception) {
            log.error("WebSocket connect token verification error connectionId={}: {}", connectionId, ex.message)
            return response(500, "Authentication error")
        }

        val userId = decoded.uid
        if (userId.isNullOrBlank() || !userRepositoryProvider().existsById(userId)) {
            log.warn("WebSocket connect rejected: unmapped user connectionId={}", connectionId)
            return response(403, "Forbidden")
        }

        return try {
            connectionRepositoryProvider().putConnection(connectionId = connectionId, userId = userId)
            log.info("WebSocket connected connectionId={} userId={}", connectionId, userId)
            response(200, "Connected")
        } catch (ex: Exception) {
            log.error("Failed to register WebSocket connectionId={}: {}", connectionId, ex.message)
            response(500, "Internal server error")
        }
    }

    private fun extractToken(event: APIGatewayV2WebSocketEvent): String? {
        val authHeader = event.headers?.entries
            ?.firstOrNull { it.key.equals("Authorization", ignoreCase = true) }
            ?.value
        if (!authHeader.isNullOrBlank() && authHeader.startsWith("Bearer ", ignoreCase = true)) {
            return authHeader.substring(7).trim().takeIf { it.isNotEmpty() }
        }
        return event.queryStringParameters?.get("token")?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun response(statusCode: Int, body: String): APIGatewayV2WebSocketResponse =
        APIGatewayV2WebSocketResponse().apply {
            this.statusCode = statusCode
            this.body = body
        }

    companion object {
        private val defaultConnectionRepository by lazy { DynamoDbConnectionRepository() }
    }
}
