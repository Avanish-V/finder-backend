package com.iotabuild.campuscircle.admin.security

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.Common.response.ApiError
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.authority.SimpleGrantedAuthority
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class AdminTokenFilter(
    private val jwtVerifier: AdminJwtVerifier,
    private val adminUserLookup: AdminUserLookup,
    private val objectMapper: ObjectMapper
) : OncePerRequestFilter() {

    private val log = LoggerFactory.getLogger(AdminTokenFilter::class.java)

    private fun resolvePath(request: HttpServletRequest): String {
        val servletPath = request.servletPath
        return if (!servletPath.isNullOrBlank()) servletPath else request.requestURI
    }

    override fun shouldNotFilter(request: HttpServletRequest): Boolean {
        if (request.method.equals("OPTIONS", ignoreCase = true)) {
            return true
        }
        return !resolvePath(request).startsWith("/api/v1/admin/")
    }

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain
    ) {
        val authHeader = request.getHeader("Authorization")
        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            writeError(response, HttpStatus.UNAUTHORIZED, "Missing or invalid Authorization header")
            return
        }

        val token = authHeader.removePrefix("Bearer ").trim()
        if (token.isEmpty()) {
            writeError(response, HttpStatus.UNAUTHORIZED, "Missing bearer token")
            return
        }

        val claims = try {
            jwtVerifier.verifyAccessToken(token)
        } catch (ex: InsufficientMfaAssuranceException) {
            log.warn("Admin auth rejected due to insufficient MFA assurance: path={}", resolvePath(request))
            writeError(response, HttpStatus.FORBIDDEN, "MFA verification required")
            return
        } catch (ex: InvalidAdminTokenException) {
            log.warn("Admin auth rejected due to invalid token: path={} reason={}", resolvePath(request), ex.message)
            writeError(response, HttpStatus.UNAUTHORIZED, "Unauthorized")
            return
        }

        val adminRecord = try {
            adminUserLookup.findBySupabaseUserId(claims.supabaseUserId)
        } catch (ex: Exception) {
            log.error("Admin lookup failed for path={}: {}", resolvePath(request), ex.message)
            writeError(response, HttpStatus.INTERNAL_SERVER_ERROR, "Authentication service unavailable")
            return
        }

        if (adminRecord == null || adminRecord.status != AdminStatus.ACTIVE) {
            log.warn("Admin access denied for subject={} path={}", claims.supabaseUserId, resolvePath(request))
            writeError(response, HttpStatus.FORBIDDEN, "Access denied")
            return
        }

        val principal = AdminPrincipal(
            adminId = adminRecord.id,
            supabaseUserId = adminRecord.supabaseUserId,
            email = adminRecord.email,
            role = adminRecord.role,
            aal = claims.aal
        )

        val authorities = listOf(SimpleGrantedAuthority("ROLE_${adminRecord.role.name}"))
        val authentication = UsernamePasswordAuthenticationToken(principal, null, authorities)
        SecurityContextHolder.getContext().authentication = authentication

        filterChain.doFilter(request, response)
    }

    private fun writeError(response: HttpServletResponse, status: HttpStatus, message: String) {
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_JSON_VALUE
        val body = ApiError(
            status = status.value(),
            error = status.reasonPhrase,
            message = message
        )
        response.writer.write(objectMapper.writeValueAsString(body))
    }
}
