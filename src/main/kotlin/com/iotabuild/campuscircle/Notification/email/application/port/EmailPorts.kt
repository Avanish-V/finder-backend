package com.iotabuild.campuscircle.notifications.email.application.port

import com.iotabuild.campuscircle.notifications.email.domain.model.AdminEmailAuditRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchStatus
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailRecipient
import java.time.Instant
import java.util.UUID

data class EmailSendCommand(
    val dispatchId: UUID,
    val recipientEmail: String,
    val subject: String,
    val htmlBody: String,
    val textBody: String
)

sealed interface EmailProviderResult {
    data class Sent(val providerMessageId: String?) : EmailProviderResult
    data class RetryableFailure(val reason: String) : EmailProviderResult
    data class PermanentFailure(val reason: String) : EmailProviderResult
}

interface EmailProvider {
    fun send(command: EmailSendCommand): EmailProviderResult
}

interface EmailDispatchPort {
    fun enqueueIfAbsent(record: EmailDispatchRecord): Boolean
    fun claimPendingBatch(batchSize: Int, now: Instant = Instant.now()): List<EmailDispatchRecord>
    fun markOutcome(
        id: UUID,
        status: EmailDispatchStatus,
        attemptCount: Int,
        nextAttemptAt: Instant? = null,
        providerMessageId: String? = null,
        error: String? = null
    )
    fun reclaimStaleProcessing(staleBefore: Instant): Int
    fun saveAdminAudit(audit: AdminEmailAuditRecord)
    fun getAdminAudit(auditId: UUID): AdminEmailAuditRecord?
    fun countDispatchesByAudit(auditId: UUID): Map<EmailDispatchStatus, Int>
}

interface UserEmailLookupPort {
    fun findRecipientByUserId(userId: String): EmailRecipient?
    fun findRecipientsByUserIds(userIds: Collection<String>): List<EmailRecipient>
}
