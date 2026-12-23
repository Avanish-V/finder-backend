package com.iotabuild.campuscircle.voice.webhook.api

import com.iotabuild.campuscircle.voice.webhook.application.InvalidWebhookSignatureException
import com.iotabuild.campuscircle.voice.webhook.application.LiveKitWebhookService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

@RestController
@RequestMapping("/api/v1/webhooks/livekit")
class LiveKitWebhookController(
    private val webhookService: LiveKitWebhookService
) {

    @PostMapping(consumes = ["application/webhook+json", "application/json"])
    fun receiveWebhook(
        @RequestHeader("Authorization", required = false) authHeader: String?,
        @RequestBody rawBody: String
    ): ResponseEntity<Map<String, Any>> {
        return try {
            val processed = webhookService.processRawWebhook(rawBody, authHeader)
            ResponseEntity.ok(mapOf("received" to true, "processed" to processed))
        } catch (ex: InvalidWebhookSignatureException) {
            ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(mapOf("error" to "Invalid webhook signature"))
        }
    }
}
