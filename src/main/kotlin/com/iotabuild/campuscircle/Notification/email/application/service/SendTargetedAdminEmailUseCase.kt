package com.iotabuild.campuscircle.notifications.email.application.service

import com.iotabuild.campuscircle.notifications.email.application.port.EmailDispatchPort
import com.iotabuild.campuscircle.notifications.email.application.port.UserEmailLookupPort
import com.iotabuild.campuscircle.notifications.email.domain.model.AdminEmailAuditRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchStatus
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailType
import com.iotabuild.campuscircle.notifications.email.infrastructure.template.EmailTemplateRenderer
import java.time.Instant
import java.util.UUID

data class AdminEmailPreviewResult(
    val requestedCount: Int,
    val validRecipientCount: Int,
    val missingUserIds: List<String>,
    val subject: String
)

data class AdminEmailSubmitResult(
    val auditId: UUID,
    val queuedCount: Int,
    val missingUserIds: List<String>
)

data class AdminEmailStatusResult(
    val auditId: UUID,
    val adminUserId: String,
    val subject: String,
    val totalRecipients: Int,
    val statusCounts: Map<String, Int>,
    val createdAt: Instant
)

class SendTargetedAdminEmailUseCase(
    private val emailDispatchPort: EmailDispatchPort,
    private val userEmailLookupPort: UserEmailLookupPort
) {
    fun preview(targetUserIds: List<String>, subject: String, body: String): AdminEmailPreviewResult {
        validateRequest(targetUserIds, subject, body)
        val distinctIds = targetUserIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val recipients = userEmailLookupPort.findRecipientsByUserIds(distinctIds)
        val foundIds = recipients.mapTo(mutableSetOf()) { it.userId }
        val missing = distinctIds.filter { it !in foundIds }

        return AdminEmailPreviewResult(
            requestedCount = distinctIds.size,
            validRecipientCount = recipients.size,
            missingUserIds = missing,
            subject = subject.trim()
        )
    }

    fun submit(
        adminUserId: String,
        targetUserIds: List<String>,
        subject: String,
        body: String,
        requestId: String? = null
    ): AdminEmailSubmitResult {
        validateRequest(targetUserIds, subject, body)
        val distinctIds = targetUserIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val recipients = userEmailLookupPort.findRecipientsByUserIds(distinctIds)
        val foundIds = recipients.mapTo(mutableSetOf()) { it.userId }
        val missing = distinctIds.filter { it !in foundIds }

        val auditId = UUID.randomUUID()
        val cleanSubject = subject.trim()
        val cleanBody = body.trim()
        val batchKey = requestId?.trim()?.takeIf { it.isNotEmpty() } ?: auditId.toString()

        emailDispatchPort.saveAdminAudit(
            AdminEmailAuditRecord(
                id = auditId,
                adminUserId = adminUserId,
                subject = cleanSubject,
                templateName = EmailTemplateRenderer.TEMPLATE_ADMIN_TARGETED,
                recipientCount = recipients.size,
                status = "SUBMITTED"
            )
        )

        var queued = 0
        for (recipient in recipients) {
            val enqueued = emailDispatchPort.enqueueIfAbsent(
                EmailDispatchRecord(
                    id = UUID.randomUUID(),
                    idempotencyKey = "admin:$batchKey:${recipient.userId}",
                    emailType = EmailType.ADMIN_TARGETED,
                    recipientUserId = recipient.userId,
                    recipientEmail = recipient.email,
                    subject = cleanSubject,
                    templateName = EmailTemplateRenderer.TEMPLATE_ADMIN_TARGETED,
                    templateVersion = 1,
                    templateData = mapOf(
                        "recipientName" to recipient.name,
                        "body" to cleanBody
                    ),
                    status = EmailDispatchStatus.PENDING,
                    adminAuditId = auditId
                )
            )
            if (enqueued) queued++
        }

        return AdminEmailSubmitResult(
            auditId = auditId,
            queuedCount = queued,
            missingUserIds = missing
        )
    }

    fun getStatus(auditId: UUID): AdminEmailStatusResult? {
        val audit = emailDispatchPort.getAdminAudit(auditId) ?: return null
        val counts = emailDispatchPort.countDispatchesByAudit(auditId)
            .mapKeys { it.key.name }
        return AdminEmailStatusResult(
            auditId = audit.id,
            adminUserId = audit.adminUserId,
            subject = audit.subject,
            totalRecipients = audit.recipientCount,
            statusCounts = counts,
            createdAt = audit.createdAt
        )
    }

    private fun validateRequest(targetUserIds: List<String>, subject: String, body: String) {
        val distinct = targetUserIds.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        require(distinct.isNotEmpty()) { "At least one target userId is required" }
        require(distinct.size <= MAX_RECIPIENTS_PER_REQUEST) {
            "Maximum $MAX_RECIPIENTS_PER_REQUEST recipients allowed per targeted email request"
        }
        require(subject.isNotBlank() && subject.trim().length <= MAX_SUBJECT_LENGTH) {
            "Subject must be between 1 and $MAX_SUBJECT_LENGTH characters"
        }
        require(body.isNotBlank() && body.trim().length <= MAX_BODY_LENGTH) {
            "Body must be between 1 and $MAX_BODY_LENGTH characters"
        }
    }

    companion object {
        const val MAX_RECIPIENTS_PER_REQUEST = 100
        const val MAX_SUBJECT_LENGTH = 200
        const val MAX_BODY_LENGTH = 10_000
    }
}
