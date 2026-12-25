package com.iotabuild.campuscircle.admin.security

import java.util.UUID

enum class AdminRole {
    SUPER_ADMIN,
    ADMIN,
    ANALYST
}

enum class AdminStatus {
    ACTIVE,
    DISABLED
}

data class AdminPrincipal(
    val adminId: UUID,
    val supabaseUserId: UUID,
    val email: String,
    val role: AdminRole,
    val aal: String
) {
    fun permissions(): List<String> = when (role) {
        AdminRole.SUPER_ADMIN -> listOf("admin:read", "admin:audit:read", "admin:email:send")
        AdminRole.ADMIN -> listOf("admin:read", "admin:audit:read")
        AdminRole.ANALYST -> listOf("admin:read")
    }
}
