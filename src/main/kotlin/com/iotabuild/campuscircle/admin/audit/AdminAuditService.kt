package com.iotabuild.campuscircle.admin.audit

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.admin.api.AdminAuditLogItem
import com.iotabuild.campuscircle.admin.api.PagedResponse
import com.iotabuild.campuscircle.admin.security.AdminPrincipal
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.sql.ResultSet
import java.util.UUID
import kotlin.math.ceil

@Service
class AdminAuditService(
    private val jdbcTemplate: JdbcTemplate,
    private val objectMapper: ObjectMapper
) {
    fun recordAction(
        principal: AdminPrincipal,
        action: String,
        resourceType: String,
        resourceId: String? = null,
        metadata: Map<String, Any?> = emptyMap(),
        correlationId: String? = null
    ) {
        val metadataJson = objectMapper.writeValueAsString(metadata)
        jdbcTemplate.update(
            """
            INSERT INTO private.admin_audit_logs (
                id, admin_user_id, action, resource_type, resource_id, metadata, correlation_id
            ) VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
            """.trimIndent(),
            UUID.randomUUID(),
            principal.adminId,
            action.take(100),
            resourceType.take(64),
            resourceId?.take(255),
            metadataJson,
            correlationId?.take(100)
        )
    }

    fun listAuditLogs(page: Int, size: Int, action: String?): PagedResponse<AdminAuditLogItem> {
        val safePage = page.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        val offset = safePage * safeSize
        val cleanAction = action?.trim()?.takeIf { it.isNotEmpty() }

        val whereClause = if (cleanAction != null) "WHERE l.action = ?" else ""
        val countParams = if (cleanAction != null) arrayOf<Any>(cleanAction) else emptyArray()
        val total = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM private.admin_audit_logs l $whereClause",
            Long::class.java,
            *countParams
        ) ?: 0L

        val listSql = """
            SELECT l.id, l.admin_user_id, u.email AS admin_email, l.action, l.resource_type,
                   l.resource_id, l.correlation_id, l.created_at
            FROM private.admin_audit_logs l
            LEFT JOIN private.admin_users u ON u.id = l.admin_user_id
            $whereClause
            ORDER BY l.created_at DESC
            LIMIT ? OFFSET ?
        """.trimIndent()

        val listParams = if (cleanAction != null) {
            arrayOf<Any>(cleanAction, safeSize, offset)
        } else {
            arrayOf<Any>(safeSize, offset)
        }

        val items = jdbcTemplate.query(listSql, { rs: ResultSet, _: Int ->
            AdminAuditLogItem(
                id = UUID.fromString(rs.getString("id")),
                adminUserId = UUID.fromString(rs.getString("admin_user_id")),
                adminEmail = rs.getString("admin_email"),
                action = rs.getString("action"),
                resourceType = rs.getString("resource_type"),
                resourceId = rs.getString("resource_id"),
                correlationId = rs.getString("correlation_id"),
                createdAt = rs.getTimestamp("created_at").toInstant()
            )
        }, *listParams)

        val totalPages = if (total == 0L) 0 else ceil(total.toDouble() / safeSize).toInt()
        return PagedResponse(
            items = items,
            page = safePage,
            size = safeSize,
            totalElements = total,
            totalPages = totalPages
        )
    }
}
