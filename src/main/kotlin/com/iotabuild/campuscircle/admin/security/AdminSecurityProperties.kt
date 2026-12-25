package com.iotabuild.campuscircle.admin.security

import jakarta.annotation.PostConstruct
import org.slf4j.LoggerFactory
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component

@Component
@ConfigurationProperties(prefix = "collabit.admin.auth")
class AdminSecurityProperties(
    private val environment: Environment
) {
    private val log = LoggerFactory.getLogger(AdminSecurityProperties::class.java)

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
        val raw = if (fromEnv.isNotEmpty()) {
            fromEnv.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        } else {
            allowedOrigins
        }
        return raw.map { it.trimEnd('/') }.filter { !it.contains("*") }
    }

    @PostConstruct
    fun validateInProd() {
        if ("prod" in environment.activeProfiles) {
            if (resolvedIssuer().isBlank() || resolvedJwksUri().isBlank()) {
                // Non-HTTP worker Lambdas share this Spring context without admin auth env vars;
                // SupabaseJwtVerifier still fails closed (401) if /api/v1/admin/** is ever called.
                log.warn("Admin JWT issuer/JWKS not configured; admin endpoints will reject all requests.")
            }
            if (resolvedAllowedOrigins().isEmpty()) {
                log.warn("No explicit ADMIN_ALLOWED_ORIGINS configured for prod admin CORS.")
            }
        }
    }
}
