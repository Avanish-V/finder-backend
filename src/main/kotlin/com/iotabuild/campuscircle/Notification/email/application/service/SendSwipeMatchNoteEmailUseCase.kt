package com.iotabuild.campuscircle.notifications.email.application.service

import com.iotabuild.campuscircle.notifications.email.application.port.EmailDispatchPort
import com.iotabuild.campuscircle.notifications.email.application.port.UserEmailLookupPort
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchStatus
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailType
import com.iotabuild.campuscircle.notifications.email.infrastructure.template.EmailTemplateRenderer
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.UUID

class SendSwipeMatchNoteEmailUseCase(
    private val emailDispatchPort: EmailDispatchPort,
    private val userEmailLookupPort: UserEmailLookupPort,
    private val preferencePort: NotificationPreferencePort
) {
    private val log = LoggerFactory.getLogger(SendSwipeMatchNoteEmailUseCase::class.java)

    fun enqueueForSwipeMatchNote(
        roomId: UUID,
        senderUserId: String,
        recipientUserId: String,
        noteText: String?
    ): Boolean {
        if (noteText.isNullOrBlank() || senderUserId == recipientUserId) {
            return false
        }

        val recipient = userEmailLookupPort.findRecipientByUserId(recipientUserId) ?: run {
            log.info("Skipping swipe-match note email: no email for recipient={}", recipientUserId)
            return false
        }
        val senderName = userEmailLookupPort.findRecipientByUserId(senderUserId)?.name ?: "Someone on Collabit"

        val prefs = preferencePort.getOrDefault(recipientUserId)
        val initialStatus = if (prefs.swipeNoteEmailEnabled) {
            EmailDispatchStatus.PENDING
        } else {
            EmailDispatchStatus.SUPPRESSED
        }

        val record = EmailDispatchRecord(
            id = UUID.randomUUID(),
            idempotencyKey = "swipe-note:$roomId:$recipientUserId",
            emailType = EmailType.SWIPE_MATCH_NOTE,
            recipientUserId = recipientUserId,
            recipientEmail = recipient.email,
            subject = "$senderName sent you a note on Collabit",
            templateName = EmailTemplateRenderer.TEMPLATE_SWIPE_MATCH_NOTE,
            templateVersion = 1,
            templateData = mapOf(
                "recipientName" to recipient.name,
                "senderName" to senderName
            ),
            status = initialStatus,
            nextAttemptAt = Instant.now(),
            lastError = if (initialStatus == EmailDispatchStatus.SUPPRESSED) "Suppressed by user email preference" else null
        )

        return emailDispatchPort.enqueueIfAbsent(record)
    }
}
