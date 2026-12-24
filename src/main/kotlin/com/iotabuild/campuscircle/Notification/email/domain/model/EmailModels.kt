package com.iotabuild.campuscircle.notifications.email.domain.model

import java.time.Instant
import java.util.UUID

enum class EmailType {
    SWIPE_MATCH_NOTE,
    ADMIN_TARGETED
}

enum class EmailDispatchStatus {
    PENDING,
    PROCESSING,
    SENT,
    RETRYABLE_FAILURE,
    PERMANENT_FAILURE,
    SUPPRESSED
}

data class EmailRecipient(
    val userId: String,
    val email: String,
    val name: String
)

data class EmailDispatchRecord(
    val id: UUID,
    val idempotencyKey: String,
    val emailType: EmailType,
    val recipientUserId: String?,
    val recipientEmail: String,
    val subject: String,
    val templateName: String,
    val templateVersion: Int = 1,
    val templateData: Map<String, String>,
    val status: EmailDispatchStatus,
    val attemptCount: Int = 0,
    val nextAttemptAt: Instant = Instant.now(),
    val providerMessageId: String? = null,
    val lastError: String? = null,
    val adminAuditId: UUID? = null,
    val createdAt: Instant = Instant.now()
)

data class AdminEmailAuditRecord(
    val id: UUID,
    val adminUserId: String,
    val subject: String,
    val templateName: String,
    val recipientCount: Int,
    val status: String,
    val createdAt: Instant = Instant.now()
)
