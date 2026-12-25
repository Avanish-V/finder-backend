package com.iotabuild.campuscircle.admin.security

import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.security.oauth2.jwt.JwtException
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.stereotype.Component
import java.util.UUID

data class VerifiedSupabaseClaims(
    val supabaseUserId: UUID,
    val email: String?,
    val aal: String
)

class InvalidAdminTokenException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)
class InsufficientMfaAssuranceException(message: String) : RuntimeException(message)

interface AdminJwtVerifier {
    fun verifyAccessToken(token: String): VerifiedSupabaseClaims
}

@Component
class SupabaseJwtVerifier(
    private val properties: AdminSecurityProperties,
    private val customJwtDecoder: JwtDecoder? = null
) : AdminJwtVerifier {

    private val decoder: JwtDecoder? by lazy {
        customJwtDecoder ?: buildNimbusDecoder()
    }

    private fun buildNimbusDecoder(): JwtDecoder? {
        val jwksUri = properties.resolvedJwksUri()
        val issuer = properties.resolvedIssuer()
        if (jwksUri.isBlank() || issuer.isBlank()) {
            return null
        }
        val nimbusDecoder = NimbusJwtDecoder.withJwkSetUri(jwksUri)
            .jwsAlgorithm(SignatureAlgorithm.ES256)
            .build()

        val validators = DelegatingOAuth2TokenValidator(
            JwtTimestampValidator(),
            JwtIssuerValidator(issuer),
            AudienceValidator(properties.resolvedAudience())
        )
        nimbusDecoder.setJwtValidator(validators)
        return nimbusDecoder
    }

    override fun verifyAccessToken(token: String): VerifiedSupabaseClaims {
        val activeDecoder = decoder
            ?: throw InvalidAdminTokenException("Admin JWT verifier is not configured")

        val jwt: Jwt = try {
            activeDecoder.decode(token)
        } catch (ex: JwtException) {
            throw InvalidAdminTokenException("Invalid or expired access token", ex)
        }

        val subClaim = jwt.subject?.trim()
            ?: throw InvalidAdminTokenException("Token missing subject")

        val supabaseUserId = try {
            UUID.fromString(subClaim)
        } catch (ex: IllegalArgumentException) {
            throw InvalidAdminTokenException("Token subject is not a valid UUID", ex)
        }

        val aal = jwt.getClaimAsString("aal")?.trim()?.lowercase() ?: ""
        if (aal != "aal2") {
            throw InsufficientMfaAssuranceException("MFA verification (aal2) is required")
        }

        val email = jwt.getClaimAsString("email")?.trim()?.lowercase()
        return VerifiedSupabaseClaims(
            supabaseUserId = supabaseUserId,
            email = email,
            aal = aal
        )
    }

    private class AudienceValidator(private val expectedAudience: String) : OAuth2TokenValidator<Jwt> {
        override fun validate(token: Jwt): OAuth2TokenValidatorResult {
            val audiences = token.audience ?: emptyList()
            return if (expectedAudience in audiences) {
                OAuth2TokenValidatorResult.success()
            } else {
                OAuth2TokenValidatorResult.failure(
                    OAuth2Error("invalid_token", "Missing required audience", null)
                )
            }
        }
    }
}
