package com.iotabuild.campuscircle.admin.email

import com.iotabuild.campuscircle.admin.api.PagedResponse
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.sql.ResultSet
import java.time.Instant
import java.util.UUID
import kotlin.math.ceil

data class AdminEmailTemplateDto(
    val id: UUID,
    val name: String,
    val subject: String,
    val body: String,
    val createdBy: UUID?,
    val createdAt: Instant,
    val updatedAt: Instant
)

data class UpsertEmailTemplateRequest(
    val name: String,
    val subject: String,
    val body: String
)

data class AdminEmailCampaignSummary(
    val auditId: UUID,
    val adminUserId: String,
    val subject: String,
    val templateName: String,
    val recipientCount: Int,
    val status: String,
    val sentCount: Long,
    val pendingCount: Long,
    val failedCount: Long,
    val createdAt: Instant
)

@Service
class AdminEmailCampaignService(
    private val jdbcTemplate: JdbcTemplate
) {
    fun listTemplates(): List<AdminEmailTemplateDto> {
        val sql = """
            SELECT id, name, subject, body, created_by, created_at, updated_at
            FROM private.admin_email_templates
            ORDER BY updated_at DESC, name ASC
        """.trimIndent()

        return jdbcTemplate.query(sql) { rs: ResultSet, _: Int -> mapTemplate(rs) }
    }

    fun createTemplate(adminId: UUID, request: UpsertEmailTemplateRequest): AdminEmailTemplateDto {
        val cleanName = validateName(request.name)
        val cleanSubject = validateSubject(request.subject)
        val cleanBody = validateBody(request.body)
        val id = UUID.randomUUID()

        jdbcTemplate.update(
            """
            INSERT INTO private.admin_email_templates (id, name, subject, body, created_by)
            VALUES (?, ?, ?, ?, ?)
            """.trimIndent(),
            id,
            cleanName,
            cleanSubject,
            cleanBody,
            adminId
        )

        return getTemplateById(id)
            ?: throw IllegalStateException("Created template could not be loaded")
    }

    fun updateTemplate(id: UUID, request: UpsertEmailTemplateRequest): AdminEmailTemplateDto? {
        val cleanName = validateName(request.name)
        val cleanSubject = validateSubject(request.subject)
        val cleanBody = validateBody(request.body)

        val updated = jdbcTemplate.update(
            """
            UPDATE private.admin_email_templates
            SET name = ?, subject = ?, body = ?, updated_at = CURRENT_TIMESTAMP
            WHERE id = ?
            """.trimIndent(),
            cleanName,
            cleanSubject,
            cleanBody,
            id
        )
        if (updated == 0) return null
        return getTemplateById(id)
    }

    fun deleteTemplate(id: UUID): Boolean {
        val deleted = jdbcTemplate.update(
            "DELETE FROM private.admin_email_templates WHERE id = ?",
            id
        )
        return deleted > 0
    }

    fun listCampaigns(page: Int, size: Int): PagedResponse<AdminEmailCampaignSummary> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 50)
        val offset = safePage * safeSize

        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM public.admin_email_audits",
            Long::class.java
        ) ?: 0L

        val sql = """
            SELECT a.id, a.admin_user_id, a.subject, a.template_name, a.recipient_count, a.status, a.created_at,
                   COUNT(d.id) FILTER (WHERE d.status = 'SENT') AS sent_count,
                   COUNT(d.id) FILTER (WHERE d.status IN ('PENDING', 'PROCESSING')) AS pending_count,
                   COUNT(d.id) FILTER (WHERE d.status IN ('RETRYABLE_FAILURE', 'PERMANENT_FAILURE')) AS failed_count
            FROM public.admin_email_audits a
            LEFT JOIN public.email_dispatches d ON d.admin_audit_id = a.id
            GROUP BY a.id, a.admin_user_id, a.subject, a.template_name, a.recipient_count, a.status, a.created_at
            ORDER BY a.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val items = jdbcTemplate.query(sql, { rs: ResultSet, _: Int ->
            AdminEmailCampaignSummary(
                auditId = UUID.fromString(rs.getString("id")),
                adminUserId = rs.getString("admin_user_id"),
                subject = rs.getString("subject"),
                templateName = rs.getString("template_name"),
                recipientCount = rs.getInt("recipient_count"),
                status = rs.getString("status"),
                sentCount = rs.getLong("sent_count"),
                pendingCount = rs.getLong("pending_count"),
                failedCount = rs.getLong("failed_count"),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, safeSize, offset)

        val totalPages = if (total == 0L) 0 else ceil(total.toDouble() / safeSize).toInt()
        return PagedResponse(
            items = items,
            page = safePage,
            size = safeSize,
            totalElements = total,
            totalPages = totalPages
        )
    }

    private fun getTemplateById(id: UUID): AdminEmailTemplateDto? {
        return jdbcTemplate.query(
            """
            SELECT id, name, subject, body, created_by, created_at, updated_at
            FROM private.admin_email_templates
            WHERE id = ?
            LIMIT 1
            """.trimIndent(),
            { rs: ResultSet, _: Int -> mapTemplate(rs) },
            id
        ).firstOrNull()
    }

    private fun mapTemplate(rs: ResultSet): AdminEmailTemplateDto {
        val createdByStr = rs.getString("created_by")
        return AdminEmailTemplateDto(
            id = UUID.fromString(rs.getString("id")),
            name = rs.getString("name"),
            subject = rs.getString("subject"),
            body = rs.getString("body"),
            createdBy = createdByStr?.let { UUID.fromString(it) },
            createdAt = rs.getTimestamp("created_at").toInstant(),
            updatedAt = rs.getTimestamp("updated_at").toInstant()
        )
    }

    private fun validateName(name: String): String {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "Template name is required" }
        require(clean.length <= 120) { "Template name must be at most 120 characters" }
        return clean
    }

    private fun validateSubject(subject: String): String {
        val clean = subject.trim()
        require(clean.isNotEmpty()) { "Subject is required" }
        require(clean.length <= 255) { "Subject must be at most 255 characters" }
        return clean
    }

    private fun validateBody(body: String): String {
        val clean = body.trim()
        require(clean.isNotEmpty()) { "Body is required" }
        require(clean.length <= 10_000) { "Body must be at most 10,000 characters" }
        return clean
    }
}
