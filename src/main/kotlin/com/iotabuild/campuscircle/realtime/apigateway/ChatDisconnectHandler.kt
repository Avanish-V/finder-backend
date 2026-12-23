package com.iotabuild.campuscircle.realtime.apigateway

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketEvent
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketResponse
import org.slf4j.LoggerFactory

class ChatDisconnectHandler(
    private val connectionRepositoryProvider: () -> ConnectionRepository = { defaultConnectionRepository }
) : RequestHandler<APIGatewayV2WebSocketEvent, APIGatewayV2WebSocketResponse> {

    private val log = LoggerFactory.getLogger(ChatDisconnectHandler::class.java)

    override fun handleRequest(
        event: APIGatewayV2WebSocketEvent,
        context: Context?
    ): APIGatewayV2WebSocketResponse {
        val connectionId = event.requestContext?.connectionId
        if (!connectionId.isNullOrBlank()) {
            runCatching {
                connectionRepositoryProvider().deleteConnection(connectionId)
            }.onSuccess {
                log.info("WebSocket disconnected connectionId={}", connectionId)
            }.onFailure { ex ->
                // Idempotent cleanup: log and return 200 so API Gateway disconnect completes cleanly
                log.warn("WebSocket disconnect cleanup failed connectionId={}: {}", connectionId, ex.message)
            }
        }
        return APIGatewayV2WebSocketResponse().apply {
            statusCode = 200
            body = "Disconnected"
        }
    }

    companion object {
        private val defaultConnectionRepository by lazy { DynamoDbConnectionRepository() }
    }
}
