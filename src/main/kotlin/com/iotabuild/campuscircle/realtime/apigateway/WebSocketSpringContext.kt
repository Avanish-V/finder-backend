package com.iotabuild.campuscircle.realtime.apigateway

import com.iotabuild.campuscircle.CampuscircleApplication
import org.springframework.boot.SpringApplication
import org.springframework.boot.WebApplicationType
import org.springframework.context.ConfigurableApplicationContext

/**
 * Lazily initializes a shared Spring Boot context without starting an embedded servlet
 * container, allowing API Gateway WebSocket Lambdas to reuse existing services, JPA
 * repositories, and Firebase Admin beans.
 */
object WebSocketSpringContext {

    @Volatile
    private var context: ConfigurableApplicationContext? = null

    fun getContext(): ConfigurableApplicationContext {
        context?.let { return it }
        synchronized(this) {
            context?.let { return it }
            val app = SpringApplication(CampuscircleApplication::class.java).apply {
                webApplicationType = WebApplicationType.NONE
                // Avoid running Flyway schema checks on every WebSocket Lambda cold start unless explicitly enabled
                setDefaultProperties(
                    mapOf(
                        "spring.flyway.enabled" to (System.getenv("SPRING_FLYWAY_ENABLED") ?: "false"),
                        "spring.autoconfigure.exclude" to "org.springframework.cloud.function.serverless.web.ServerlessAutoConfiguration",
                        "spring.datasource.hikari.maximum-pool-size" to "2",
                        "spring.datasource.hikari.minimum-idle" to "0",
                        "spring.datasource.hikari.idle-timeout" to "30000"
                    )
                )
            }
            return app.run().also { context = it }
        }
    }

    inline fun <reified T : Any> getBean(): T = getContext().getBean(T::class.java)
}
