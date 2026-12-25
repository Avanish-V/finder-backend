package com.iotabuild.campuscircle.admin.security

import jakarta.annotation.PostConstruct
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component

@Component
@ConfigurationProperties(prefix = "collabit.admin.auth")
class AdminSecurityProperties(
    private val environment: Environment
) {
    var supabaseUrl: String = ""
    var issuer: String = ""
    var jwksUri: String = ""
    var expectedAudience: String = "authenticated"
    var allowedOrigins: List<String> = listOf(
        "http://localhost:8082",
        "http://localhost:5173",
        "http://localhost:3000"
    )

    private fun envOrBlank(name: String): String =
        environment.getProperty(name)?.trim().orEmpty()

    fun effectiveSupabaseUrl(): String =
        supabaseUrl.trim().ifEmpty { envOrBlank("SUPABASE_URL") }

    fun resolvedIssuer(): String =
        issuer.trim().ifEmpty { envOrBlank("SUPABASE_JWT_ISSUER") }.ifEmpty {
            val base = effectiveSupabaseUrl().trimEnd('/')
            if (base.isEmpty()) "" else "$base/auth/v1"
        }

    fun resolvedJwksUri(): String =
        jwksUri.trim().ifEmpty { envOrBlank("SUPABASE_JWKS_URI") }.ifEmpty {
            val base = effectiveSupabaseUrl().trimEnd('/')
            if (base.isEmpty()) "" else "$base/auth/v1/.well-known/jwks.json"
        }

    fun resolvedAudience(): String =
        expectedAudience.trim().ifEmpty { envOrBlank("SUPABASE_JWT_AUDIENCE") }.ifEmpty { "authenticated" }

    fun resolvedAllowedOrigins(): List<String> {
        val fromEnv = envOrBlank("ADMIN_ALLOWED_ORIGINS")
        if (fromEnv.isNotEmpty()) {
            return fromEnv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        }
        return allowedOrigins
    }

    @PostConstruct
    fun validateInProd() {
        if ("prod" in environment.activeProfiles) {
            require(resolvedIssuer().isNotBlank()) {
                "collabit.admin.auth.issuer or SUPABASE_URL must be configured in prod"
            }
            require(resolvedJwksUri().isNotBlank()) {
                "collabit.admin.auth.jwks-uri or SUPABASE_URL must be configured in prod"
            }
            val origins = resolvedAllowedOrigins()
            require(origins.isNotEmpty() && origins.none { it.contains("*") }) {
                "collabit.admin.auth.allowed-origins / ADMIN_ALLOWED_ORIGINS must list explicit origins without wildcards in prod"
            }
        }
    }
}
