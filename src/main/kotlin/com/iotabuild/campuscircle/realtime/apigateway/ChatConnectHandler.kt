package com.iotabuild.campuscircle.realtime.apigateway

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketEvent
import com.amazonaws.services.lambda.runtime.events.APIGatewayV2WebSocketResponse
import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean
import org.springframework.core.io.ClassPathResource
import java.sql.DriverManager

class ChatConnectHandler(
    private val connectionRepositoryProvider: () -> ConnectionRepository = { defaultConnectionRepository },
    private val firebaseAuthProvider: () -> FirebaseAuth = { defaultFirebaseAuth },
    private val userExistsProvider: (String) -> Boolean = { uid -> defaultUserExists(uid) }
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
        if (userId.isNullOrBlank() || !userExistsProvider(userId)) {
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

        private val defaultFirebaseAuth: FirebaseAuth by lazy {
            val app = if (FirebaseApp.getApps().isNotEmpty()) {
                FirebaseApp.getInstance()
            } else {
                val serviceAccount = ClassPathResource("firebase/firebase-service.json").inputStream
                val options = FirebaseOptions.builder()
                    .setCredentials(GoogleCredentials.fromStream(serviceAccount))
                    .build()
                FirebaseApp.initializeApp(options)
            }
            FirebaseAuth.getInstance(app)
        }

        private val dbConfig: Triple<String, String, String> by lazy {
            val profile = System.getenv("SPRING_PROFILES_ACTIVE") ?: "prod"
            val yaml = YamlPropertiesFactoryBean().apply {
                setResources(ClassPathResource("application-$profile.yaml"))
            }.`object`
            val url = System.getenv("SPRING_DATASOURCE_URL")
                ?: yaml?.getProperty("spring.datasource.url")
                ?: error("Missing spring.datasource.url")
            val user = System.getenv("SPRING_DATASOURCE_USERNAME")
                ?: yaml?.getProperty("spring.datasource.username")
                ?: error("Missing spring.datasource.username")
            val pass = System.getenv("SPRING_DATASOURCE_PASSWORD")
                ?: yaml?.getProperty("spring.datasource.password")
                ?: error("Missing spring.datasource.password")
            Triple(url, user, pass)
        }

        private fun defaultUserExists(uid: String): Boolean {
            val (url, user, pass) = dbConfig
            DriverManager.setLoginTimeout(5)
            DriverManager.getConnection(url, user, pass).use { conn ->
                conn.prepareStatement("SELECT 1 FROM users WHERE id = ?").use { stmt ->
                    stmt.queryTimeout = 5
                    stmt.setString(1, uid)
                    stmt.executeQuery().use { rs ->
                        return rs.next()
                    }
                }
            }
        }
    }
}
