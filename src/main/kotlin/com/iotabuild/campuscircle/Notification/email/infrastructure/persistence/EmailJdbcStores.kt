package com.iotabuild.campuscircle.notifications.email.infrastructure.persistence

import com.fasterxml.jackson.core.type.TypeReference
import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.notifications.email.application.port.EmailDispatchPort
import com.iotabuild.campuscircle.notifications.email.application.port.UserEmailLookupPort
import com.iotabuild.campuscircle.notifications.email.domain.model.AdminEmailAuditRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchStatus
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailRecipient
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class EmailDispatchJdbcStore(
    private val jdbcTemplate: JdbcTemplate,
    private val objectMapper: ObjectMapper
) : EmailDispatchPort {

    private val mapTypeRef = object : TypeReference<Map<String, String>>() {}

    @Transactional
    override fun enqueueIfAbsent(record: EmailDispatchRecord): Boolean {
        val nowTs = Timestamp.from(record.createdAt)
        val templateDataJson = objectMapper.writeValueAsString(record.templateData)
        val inserted = jdbcTemplate.update(
            """
            INSERT INTO email_dispatches (
                id, idempotency_key, email_type, recipient_user_id, recipient_email,
                subject, template_name, template_version, template_data, status,
                attempt_count, next_attempt_at, last_error, admin_audit_id, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (idempotency_key) DO NOTHING
            """.trimIndent(),
            record.id,
            record.idempotencyKey,
            record.emailType.name,
            record.recipientUserId,
            record.recipientEmail,
            record.subject,
            record.templateName,
            record.templateVersion,
            templateDataJson,
            record.status.name,
            record.attemptCount,
            Timestamp.from(record.nextAttemptAt),
            record.lastError?.take(500),
            record.adminAuditId,
            nowTs,
            nowTs
        )
        return inserted == 1
    }

    @Transactional
    override fun claimPendingBatch(batchSize: Int, now: Instant): List<EmailDispatchRecord> {
        val nowTs = Timestamp.from(now)
        return jdbcTemplate.query(
            """
            WITH candidates AS (
                SELECT id
                FROM email_dispatches
                WHERE status IN ('PENDING', 'RETRYABLE_FAILURE')
                  AND next_attempt_at <= ?
                ORDER BY created_at ASC
                LIMIT ?
                FOR UPDATE SKIP LOCKED
            )
            UPDATE email_dispatches d
            SET status = 'PROCESSING', locked_at = ?, updated_at = ?
            FROM candidates c
            WHERE d.id = c.id
            RETURNING d.id, d.idempotency_key, d.email_type, d.recipient_user_id,
                      d.recipient_email, d.subject, d.template_name, d.template_version,
                      d.template_data::text AS template_data, d.status, d.attempt_count,
                      d.next_attempt_at, d.provider_message_id, d.last_error,
                      d.admin_audit_id, d.created_at
            """.trimIndent(),
            { rs, _ ->
                val dataMap = objectMapper.readValue(rs.getString("template_data"), mapTypeRef)
                EmailDispatchRecord(
                    id = UUID.fromString(rs.getString("id")),
                    idempotencyKey = rs.getString("idempotency_key"),
                    emailType = EmailType.valueOf(rs.getString("email_type")),
                    recipientUserId = rs.getString("recipient_user_id"),
                    recipientEmail = rs.getString("recipient_email"),
                    subject = rs.getString("subject"),
                    templateName = rs.getString("template_name"),
                    templateVersion = rs.getInt("template_version"),
                    templateData = dataMap,
                    status = EmailDispatchStatus.valueOf(rs.getString("status")),
                    attemptCount = rs.getInt("attempt_count"),
                    nextAttemptAt = rs.getTimestamp("next_attempt_at").toInstant(),
                    providerMessageId = rs.getString("provider_message_id"),
                    lastError = rs.getString("last_error"),
                    adminAuditId = rs.getString("admin_audit_id")?.let(UUID::fromString),
                    createdAt = rs.getTimestamp("created_at").toInstant()
                )
            },
            nowTs,
            batchSize,
            nowTs,
            nowTs
        )
    }

    @Transactional
    override fun markOutcome(
        id: UUID,
        status: EmailDispatchStatus,
        attemptCount: Int,
        nextAttemptAt: Instant?,
        providerMessageId: String?,
        error: String?
    ) {
        val nowTs = Timestamp.from(Instant.now())
        jdbcTemplate.update(
            """
            UPDATE email_dispatches
            SET status = ?,
                attempt_count = ?,
                next_attempt_at = COALESCE(?, next_attempt_at),
                locked_at = NULL,
                provider_message_id = COALESCE(?, provider_message_id),
                last_error = ?,
                updated_at = ?
            WHERE id = ?
            """.trimIndent(),
            status.name,
            attemptCount,
            nextAttemptAt?.let(Timestamp::from),
            providerMessageId,
            error?.take(500),
            nowTs,
            id
        )
    }

    @Transactional
    override fun reclaimStaleProcessing(staleBefore: Instant): Int {
        val nowTs = Timestamp.from(Instant.now())
        return jdbcTemplate.update(
            """
            UPDATE email_dispatches
            SET status = 'RETRYABLE_FAILURE', locked_at = NULL, updated_at = ?
            WHERE status = 'PROCESSING' AND locked_at < ?
            """.trimIndent(),
            nowTs,
            Timestamp.from(staleBefore)
        )
    }

    @Transactional
    override fun saveAdminAudit(audit: AdminEmailAuditRecord) {
        jdbcTemplate.update(
            """
            INSERT INTO admin_email_audits (
                id, admin_user_id, subject, template_name, recipient_count, status, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
            audit.id,
            audit.adminUserId,
            audit.subject,
            audit.templateName,
            audit.recipientCount,
            audit.status,
            Timestamp.from(audit.createdAt)
        )
    }

    override fun getAdminAudit(auditId: UUID): AdminEmailAuditRecord? {
        return jdbcTemplate.query(
            """
            SELECT id, admin_user_id, subject, template_name, recipient_count, status, created_at
            FROM admin_email_audits
            WHERE id = ?
            """.trimIndent(),
            { rs, _ ->
                AdminEmailAuditRecord(
                    id = UUID.fromString(rs.getString("id")),
                    adminUserId = rs.getString("admin_user_id"),
                    subject = rs.getString("subject"),
                    templateName = rs.getString("template_name"),
                    recipientCount = rs.getInt("recipient_count"),
                    status = rs.getString("status"),
                    createdAt = rs.getTimestamp("created_at").toInstant()
                )
            },
            auditId
        ).firstOrNull()
    }

    override fun countDispatchesByAudit(auditId: UUID): Map<EmailDispatchStatus, Int> {
        val rows = jdbcTemplate.query(
            """
            SELECT status, COUNT(*) AS cnt
            FROM email_dispatches
            WHERE admin_audit_id = ?
            GROUP BY status
            """.trimIndent(),
            { rs, _ ->
                EmailDispatchStatus.valueOf(rs.getString("status")) to rs.getInt("cnt")
            },
            auditId
        )
        return rows.toMap()
    }
}

@Repository
class UserEmailLookupJdbcStore(
    private val jdbcTemplate: JdbcTemplate
) : UserEmailLookupPort {

    override fun findRecipientByUserId(userId: String): EmailRecipient? {
        return jdbcTemplate.query(
            """
            SELECT id, email, name
            FROM users
            WHERE id = ? AND email IS NOT NULL AND TRIM(email) <> ''
            """.trimIndent(),
            { rs, _ ->
                EmailRecipient(
                    userId = rs.getString("id"),
                    email = rs.getString("email").trim(),
                    name = rs.getString("name")?.trim().orEmpty()
                )
            },
            userId
        ).firstOrNull()
    }

    override fun findRecipientsByUserIds(userIds: Collection<String>): List<EmailRecipient> {
        if (userIds.isEmpty()) return emptyList()
        val placeholders = userIds.joinToString(",") { "?" }
        return jdbcTemplate.query(
            """
            SELECT id, email, name
            FROM users
            WHERE id IN ($placeholders) AND email IS NOT NULL AND TRIM(email) <> ''
            """.trimIndent(),
            { rs, _ ->
                EmailRecipient(
                    userId = rs.getString("id"),
                    email = rs.getString("email").trim(),
                    name = rs.getString("name")?.trim().orEmpty()
                )
            },
            *userIds.toTypedArray()
        )
    }
}
