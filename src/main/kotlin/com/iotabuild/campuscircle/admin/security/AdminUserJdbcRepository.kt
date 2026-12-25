package com.iotabuild.campuscircle.admin.security

import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.util.UUID

data class AdminUserRecord(
    val id: UUID,
    val supabaseUserId: UUID,
    val email: String,
    val role: AdminRole,
    val status: AdminStatus
)

interface AdminUserLookup {
    fun findBySupabaseUserId(supabaseUserId: UUID): AdminUserRecord?
}

@Repository
class AdminUserJdbcRepository(
    private val jdbcTemplate: JdbcTemplate
) : AdminUserLookup {

    override fun findBySupabaseUserId(supabaseUserId: UUID): AdminUserRecord? {
        val sql = """
            SELECT id, supabase_user_id, email, role, status
            FROM private.admin_users
            WHERE supabase_user_id = ?
            LIMIT 1
        """.trimIndent()

        return jdbcTemplate.query(sql, { rs: ResultSet, _: Int ->
            AdminUserRecord(
                id = UUID.fromString(rs.getString("id")),
                supabaseUserId = UUID.fromString(rs.getString("supabase_user_id")),
                email = rs.getString("email"),
                role = AdminRole.valueOf(rs.getString("role")),
                status = AdminStatus.valueOf(rs.getString("status"))
            )
        }, supabaseUserId).firstOrNull()
    }
}
