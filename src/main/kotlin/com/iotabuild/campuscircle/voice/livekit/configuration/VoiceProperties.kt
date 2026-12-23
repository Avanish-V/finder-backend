package com.iotabuild.campuscircle.voice.livekit.configuration

import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Configuration

@ConfigurationProperties(prefix = "voice")
data class VoiceProperties(
    val enabled: Boolean = true,
    val room: RoomProperties = RoomProperties(),
    val reconciliation: ReconciliationProperties = ReconciliationProperties()
) {
    data class RoomProperties(
        val defaultCapacity: Int = 20,
        val maxCapacity: Int = 20,
        val hostGracePeriodSeconds: Long = 60,
        val reservationTimeoutSeconds: Long = 60,
        val tokenTtlSeconds: Long = 1800
    )

    data class ReconciliationProperties(
        val secret: String = ""
    )
}

@ConfigurationProperties(prefix = "livekit")
data class LiveKitProperties(
    val url: String = "http://localhost:7880",
    val apiKey: String = "",
    val apiSecret: String = ""
) {
    fun isConfigured(): Boolean = url.isNotBlank() && apiKey.isNotBlank() && apiSecret.isNotBlank()

    /**
     * Converts an HTTP(S) LiveKit control URL into the corresponding WS(S) client URL if needed,
     * or preserves WS(S) if already configured as such.
     */
    fun clientWebSocketUrl(): String = when {
        url.startsWith("https://") -> "wss://" + url.removePrefix("https://")
        url.startsWith("http://") -> "ws://" + url.removePrefix("http://")
        else -> url
    }

    /**
     * Returns the HTTP(S) URL for server-to-server RoomServiceClient API calls.
     */
    fun serverHttpUrl(): String = when {
        url.startsWith("wss://") -> "https://" + url.removePrefix("wss://")
        url.startsWith("ws://") -> "http://" + url.removePrefix("ws://")
        else -> url
    }
}

@Configuration
@EnableConfigurationProperties(VoiceProperties::class, LiveKitProperties::class)
class VoiceConfig
