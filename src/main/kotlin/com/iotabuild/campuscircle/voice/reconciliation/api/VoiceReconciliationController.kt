package com.iotabuild.campuscircle.voice.reconciliation.api

import com.iotabuild.campuscircle.voice.livekit.configuration.VoiceProperties
import com.iotabuild.campuscircle.voice.reconciliation.application.VoiceReconciliationResult
import com.iotabuild.campuscircle.voice.reconciliation.application.VoiceReconciliationService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@RestController
@RequestMapping("/api/v1/voice/reconcile")
class VoiceReconciliationController(
    private val voiceProperties: VoiceProperties,
    private val reconciliationService: VoiceReconciliationService
) {

    @PostMapping
    fun reconcile(
        @RequestHeader("X-Voice-Reconciliation-Secret", required = false) providedSecret: String?
    ): ResponseEntity<Any> {
        val expectedSecret = voiceProperties.reconciliation.secret
        if (expectedSecret.isBlank() || providedSecret.isNullOrBlank()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(mapOf("error" to "Unauthorized reconciliation request"))
        }

        val matches = MessageDigest.isEqual(
            expectedSecret.toByteArray(StandardCharsets.UTF_8),
            providedSecret.toByteArray(StandardCharsets.UTF_8)
        )
        if (!matches) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(mapOf("error" to "Invalid reconciliation secret"))
        }

        val result: VoiceReconciliationResult = reconciliationService.reconcile()
        return ResponseEntity.ok(result)
    }
}
