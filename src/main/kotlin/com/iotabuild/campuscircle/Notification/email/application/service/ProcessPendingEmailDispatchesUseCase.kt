package com.iotabuild.campuscircle.notifications.email.application.service

import com.iotabuild.campuscircle.notifications.email.application.port.EmailDispatchPort
import com.iotabuild.campuscircle.notifications.email.application.port.EmailProvider
import com.iotabuild.campuscircle.notifications.email.application.port.EmailProviderResult
import com.iotabuild.campuscircle.notifications.email.application.port.EmailSendCommand
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchStatus
import com.iotabuild.campuscircle.notifications.email.infrastructure.template.EmailTemplateRenderer
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import kotlin.math.min

class ProcessPendingEmailDispatchesUseCase(
    private val emailDispatchPort: EmailDispatchPort,
    private val emailProvider: EmailProvider,
    private val supportEmail: String
) {
    private val log = LoggerFactory.getLogger(ProcessPendingEmailDispatchesUseCase::class.java)

    fun processNextBatch(batchSize: Int = DEFAULT_BATCH_SIZE, now: Instant = Instant.now()): Int {
        val reclaimed = emailDispatchPort.reclaimStaleProcessing(now.minus(STALE_CLAIM_AGE))
        if (reclaimed > 0) {
            log.warn("Reclaimed {} stale PROCESSING email dispatches", reclaimed)
        }

        val claimed = emailDispatchPort.claimPendingBatch(batchSize.coerceIn(1, MAX_BATCH_SIZE), now)
        if (claimed.isEmpty()) return 0

        var processed = 0
        for (record in claimed) {
            val rendered = try {
                EmailTemplateRenderer.render(
                    templateName = record.templateName,
                    subject = record.subject,
                    data = record.templateData,
                    supportEmail = supportEmail
                )
            } catch (ex: Exception) {
                emailDispatchPort.markOutcome(
                    id = record.id,
                    status = EmailDispatchStatus.PERMANENT_FAILURE,
                    attemptCount = record.attemptCount + 1,
                    error = "Template render failure: ${ex.message}".take(450)
                )
                continue
            }

            val nextAttempt = record.attemptCount + 1
            when (val result = emailProvider.send(
                EmailSendCommand(
                    dispatchId = record.id,
                    recipientEmail = record.recipientEmail,
                    subject = rendered.subject,
                    htmlBody = rendered.htmlBody,
                    textBody = rendered.textBody
                )
            )) {
                is EmailProviderResult.Sent -> {
                    emailDispatchPort.markOutcome(
                        id = record.id,
                        status = EmailDispatchStatus.SENT,
                        attemptCount = nextAttempt,
                        providerMessageId = result.providerMessageId
                    )
                    processed++
                }
                is EmailProviderResult.PermanentFailure -> {
                    emailDispatchPort.markOutcome(
                        id = record.id,
                        status = EmailDispatchStatus.PERMANENT_FAILURE,
                        attemptCount = nextAttempt,
                        error = result.reason.take(450)
                    )
                }
                is EmailProviderResult.RetryableFailure -> {
                    val permanent = nextAttempt >= MAX_ATTEMPTS
                    val backoffSeconds = min(600L, 15L shl min(nextAttempt - 1, 5))
                    emailDispatchPort.markOutcome(
                        id = record.id,
                        status = if (permanent) EmailDispatchStatus.PERMANENT_FAILURE else EmailDispatchStatus.RETRYABLE_FAILURE,
                        attemptCount = nextAttempt,
                        nextAttemptAt = if (permanent) null else now.plusSeconds(backoffSeconds),
                        error = result.reason.take(450)
                    )
                }
            }
        }
        return processed
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 10
        const val MAX_BATCH_SIZE = 25
        const val MAX_ATTEMPTS = 6
        val STALE_CLAIM_AGE: Duration = Duration.ofMinutes(2)
    }
}
