package com.iotabuild.campuscircle.realtime.apigateway

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.realtime.model.SocketEvent
import org.slf4j.LoggerFactory
import software.amazon.awssdk.core.SdkBytes
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.apigatewaymanagementapi.ApiGatewayManagementApiClient
import software.amazon.awssdk.services.apigatewaymanagementapi.model.ApiGatewayManagementApiException
import software.amazon.awssdk.services.apigatewaymanagementapi.model.GoneException
import software.amazon.awssdk.services.apigatewaymanagementapi.model.LimitExceededException
import software.amazon.awssdk.services.apigatewaymanagementapi.model.PostToConnectionRequest
import java.net.URI

class ApiGatewaySocketPublisher(
    private val connectionRepository: ConnectionRepository,
    private val objectMapper: ObjectMapper,
    private val managementClient: ApiGatewayManagementApiClient = createDefaultClient()
) {

    private val log = LoggerFactory.getLogger(ApiGatewaySocketPublisher::class.java)

    fun sendToUser(userId: String, event: SocketEvent) {
        val connections = connectionRepository.getConnectionsByUserId(userId)
        if (connections.isEmpty()) return

        val payloadJson = objectMapper.writeValueAsString(event)
        for (connectionId in connections) {
            postToConnection(connectionId, payloadJson)
        }
    }

    fun sendToConnection(connectionId: String, event: SocketEvent): Boolean {
        val payloadJson = objectMapper.writeValueAsString(event)
        return postToConnection(connectionId, payloadJson)
    }

    fun postToConnection(connectionId: String, payloadJson: String): Boolean {
        val bytes = SdkBytes.fromUtf8String(payloadJson)
        val request = PostToConnectionRequest.builder()
            .connectionId(connectionId)
            .data(bytes)
            .build()

        var attempt = 0
        while (true) {
            try {
                managementClient.postToConnection(request)
                return true
            } catch (ex: GoneException) {
                log.info("Removing stale WebSocket connectionId={}", connectionId)
                runCatching { connectionRepository.deleteConnection(connectionId) }
                    .onFailure { cleanupEx ->
                        log.warn("Failed deleting stale connectionId={}: {}", connectionId, cleanupEx.message)
                    }
                return false
            } catch (ex: LimitExceededException) {
                if (attempt >= MAX_RETRIES) {
                    log.warn("Throttled posting to connectionId={} after {} retries", connectionId, attempt)
                    return false
                }
                attempt++
                Thread.sleep(RETRY_BACKOFF_MS[attempt - 1])
            } catch (ex: ApiGatewayManagementApiException) {
                val isTransient = ex.statusCode() >= 500
                if (isTransient && attempt < MAX_RETRIES) {
                    attempt++
                    Thread.sleep(RETRY_BACKOFF_MS[attempt - 1])
                    continue
                }
                log.warn(
                    "API Gateway postToConnection failed for connectionId={} status={}",
                    connectionId,
                    ex.statusCode()
                )
                return false
            } catch (ex: Exception) {
                log.warn("Unexpected error posting to connectionId={}: {}", connectionId, ex.message)
                return false
            }
        }
    }

    companion object {
        private const val MAX_RETRIES = 2
        private val RETRY_BACKOFF_MS = longArrayOf(50L, 150L)

        private fun createDefaultClient(): ApiGatewayManagementApiClient {
            val endpoint = System.getenv("WS_MANAGEMENT_ENDPOINT")
                ?: throw IllegalStateException("WS_MANAGEMENT_ENDPOINT environment variable is not configured")
            val region = System.getenv("AWS_REGION") ?: "ap-south-1"
            return ApiGatewayManagementApiClient.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(region))
                .build()
        }
    }
}
