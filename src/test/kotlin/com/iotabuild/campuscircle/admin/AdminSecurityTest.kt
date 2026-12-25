package com.iotabuild.campuscircle.admin

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.google.firebase.auth.FirebaseAuth
import com.iotabuild.campuscircle.Common.config.FirebaseAuthService.FirebaseTokenFilter
import com.iotabuild.campuscircle.Common.config.FirebaseAuthService.SecurityConfig
import com.iotabuild.campuscircle.admin.api.AdminAuditLogItem
import com.iotabuild.campuscircle.admin.api.AdminMonitoringController
import com.iotabuild.campuscircle.admin.api.PagedResponse
import com.iotabuild.campuscircle.admin.audit.AdminAuditService
import com.iotabuild.campuscircle.admin.repository.AdminMonitoringRepository
import com.iotabuild.campuscircle.admin.security.AdminRole
import com.iotabuild.campuscircle.admin.security.AdminSecurityProperties
import com.iotabuild.campuscircle.admin.security.AdminStatus
import com.iotabuild.campuscircle.admin.security.AdminTokenFilter
import com.iotabuild.campuscircle.admin.security.AdminUserLookup
import com.iotabuild.campuscircle.admin.security.AdminUserRecord
import com.iotabuild.campuscircle.admin.security.SupabaseJwtVerifier
import com.nimbusds.jose.JWSAlgorithm
import com.nimbusds.jose.JWSHeader
import com.nimbusds.jose.crypto.ECDSASigner
import com.nimbusds.jose.jwk.Curve
import com.nimbusds.jose.jwk.JWKSet
import com.nimbusds.jose.jwk.gen.ECKeyGenerator
import com.nimbusds.jose.jwk.source.ImmutableJWKSet
import com.nimbusds.jose.proc.JWSVerificationKeySelector
import com.nimbusds.jose.proc.SecurityContext
import com.nimbusds.jwt.JWTClaimsSet
import com.nimbusds.jwt.SignedJWT
import com.nimbusds.jwt.proc.DefaultJWTProcessor
import jakarta.servlet.Filter
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader
import org.springframework.core.env.Environment
import org.springframework.mock.web.MockServletContext
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2Error
import org.springframework.security.oauth2.core.OAuth2TokenValidator
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.security.oauth2.jwt.JwtIssuerValidator
import org.springframework.security.oauth2.jwt.JwtTimestampValidator
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import org.springframework.test.web.servlet.setup.MockMvcBuilders
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.context.support.GenericWebApplicationContext
import org.springframework.web.servlet.config.annotation.EnableWebMvc
import java.time.Instant
import java.util.Date
import java.util.UUID

class AdminSecurityTest {

    private val issuer = "https://example.supabase.co/auth/v1"
    private val ecKey = ECKeyGenerator(Curve.P_256).keyID("test-kid").generate()
    private val otherEcKey = ECKeyGenerator(Curve.P_256).keyID("other-kid").generate()

    private val activeAdminSub = UUID.randomUUID()
    private val disabledAdminSub = UUID.randomUUID()
    private val analystSub = UUID.randomUUID()
    private val unknownUserSub = UUID.randomUUID()

    private lateinit var mockMvc: MockMvc

    @org.springframework.context.annotation.Configuration
    @EnableWebMvc
    class TestMvcConfig

    @RestController
    class DummyMobileController {
        @GetMapping("/api/v1/mobile/ping-protected")
        fun protectedEndpoint(): String = "ok"
    }

    @BeforeEach
    fun setup() {
        val env = Mockito.mock(Environment::class.java)
        Mockito.`when`(env.activeProfiles).thenReturn(arrayOf("test"))

        val props = AdminSecurityProperties(env).apply {
            supabaseUrl = "https://example.supabase.co"
            expectedAudience = "authenticated"
            allowedOrigins = listOf("http://localhost:8082")
        }

        val jwtProcessor = DefaultJWTProcessor<SecurityContext>().apply {
            jwsKeySelector = JWSVerificationKeySelector(
                JWSAlgorithm.ES256,
                ImmutableJWKSet(JWKSet(ecKey.toPublicJWK()))
            )
        }
        val nimbusDecoder = NimbusJwtDecoder(jwtProcessor)
        nimbusDecoder.setJwtValidator(
            DelegatingOAuth2TokenValidator(
                JwtTimestampValidator(),
                JwtIssuerValidator(issuer),
                object : OAuth2TokenValidator<Jwt> {
                    override fun validate(token: Jwt): OAuth2TokenValidatorResult {
                        return if ("authenticated" in (token.audience ?: emptyList())) {
                            OAuth2TokenValidatorResult.success()
                        } else {
                            OAuth2TokenValidatorResult.failure(OAuth2Error("invalid_token", "bad aud", null))
                        }
                    }
                }
            )
        )

        val jwtVerifier = SupabaseJwtVerifier(props, nimbusDecoder)
        val lookup = object : AdminUserLookup {
            override fun findBySupabaseUserId(supabaseUserId: UUID): AdminUserRecord? = when (supabaseUserId) {
                activeAdminSub -> AdminUserRecord(
                    id = UUID.randomUUID(),
                    supabaseUserId = activeAdminSub,
                    email = "owner@collabbit.app",
                    role = AdminRole.SUPER_ADMIN,
                    status = AdminStatus.ACTIVE
                )
                disabledAdminSub -> AdminUserRecord(
                    id = UUID.randomUUID(),
                    supabaseUserId = disabledAdminSub,
                    email = "disabled@collabbit.app",
                    role = AdminRole.ADMIN,
                    status = AdminStatus.DISABLED
                )
                analystSub -> AdminUserRecord(
                    id = UUID.randomUUID(),
                    supabaseUserId = analystSub,
                    email = "analyst@collabbit.app",
                    role = AdminRole.ANALYST,
                    status = AdminStatus.ACTIVE
                )
                else -> null
            }
        }

        val objectMapper = ObjectMapper().registerModule(JavaTimeModule())
        val adminTokenFilter = AdminTokenFilter(jwtVerifier, lookup, objectMapper)

        val firebaseAuth = Mockito.mock(FirebaseAuth::class.java)
        Mockito.`when`(firebaseAuth.verifyIdToken(Mockito.anyString())).thenThrow(RuntimeException("Invalid Firebase token"))
        val firebaseFilter = FirebaseTokenFilter(firebaseAuth)

        val monitoringRepo = Mockito.mock(AdminMonitoringRepository::class.java)
        val auditService = Mockito.mock(AdminAuditService::class.java)
        Mockito.`when`(auditService.listAuditLogs(0, 20, null)).thenReturn(
            PagedResponse(emptyList<AdminAuditLogItem>(), 0, 20, 0, 0)
        )

        val ctx = GenericWebApplicationContext()
        ctx.servletContext = MockServletContext()
        ctx.beanFactory.registerSingleton("adminSecurityProperties", props)
        ctx.beanFactory.registerSingleton("adminTokenFilter", adminTokenFilter)
        ctx.beanFactory.registerSingleton("firebaseTokenFilter", firebaseFilter)
        ctx.beanFactory.registerSingleton("adminMonitoringRepository", monitoringRepo)
        ctx.beanFactory.registerSingleton("adminAuditService", auditService)
        val reader = AnnotatedBeanDefinitionReader(ctx)
        reader.register(TestMvcConfig::class.java)
        reader.register(SecurityConfig::class.java)
        reader.register(AdminMonitoringController::class.java)
        reader.register(DummyMobileController::class.java)
        ctx.refresh()

        val securityFilter = ctx.getBean("springSecurityFilterChain", Filter::class.java)
        mockMvc = MockMvcBuilders.webAppContextSetup(ctx)
            .addFilters<org.springframework.test.web.servlet.setup.DefaultMockMvcBuilder>(securityFilter)
            .build()
    }

    private fun signToken(
        sub: UUID = activeAdminSub,
        aal: String? = "aal2",
        iss: String = issuer,
        aud: String = "authenticated",
        expOffsetSeconds: Long = 300,
        signingKey: com.nimbusds.jose.jwk.ECKey = ecKey
    ): String {
        val now = Instant.now()
        val builder = JWTClaimsSet.Builder()
            .subject(sub.toString())
            .issuer(iss)
            .audience(aud)
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(expOffsetSeconds)))
            .claim("email", "owner@collabbit.app")
        if (aal != null) {
            builder.claim("aal", aal)
        }
        val signedJwt = SignedJWT(
            JWSHeader.Builder(JWSAlgorithm.ES256).keyID(signingKey.keyID).build(),
            builder.build()
        )
        signedJwt.sign(ECDSASigner(signingKey))
        return signedJwt.serialize()
    }

    @Test
    fun `valid active super admin with aal2 is allowed on admin me`() {
        val token = signToken()
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.email").value("owner@collabbit.app"))
            .andExpect(jsonPath("$.role").value("SUPER_ADMIN"))
            .andExpect(jsonPath("$.aal").value("aal2"))
    }

    @Test
    fun `missing token returns 401`() {
        mockMvc.perform(get("/api/v1/admin/me"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `malformed token returns 401`() {
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer not-a-jwt"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `invalid signature returns 401`() {
        val token = signToken(signingKey = otherEcKey)
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `wrong issuer returns 401`() {
        val token = signToken(iss = "https://evil.supabase.co/auth/v1")
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `wrong audience returns 401`() {
        val token = signToken(aud = "anon")
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `expired token returns 401`() {
        val token = signToken(expOffsetSeconds = -60)
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `aal1 token returns 403`() {
        val token = signToken(aal = "aal1")
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `valid supabase user not in admin table returns 403`() {
        val token = signToken(sub = unknownUserSub)
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `disabled admin returns 403`() {
        val token = signToken(sub = disabledAdminSub)
        mockMvc.perform(get("/api/v1/admin/me").header("Authorization", "Bearer $token"))
            .andExpect(status().isForbidden)
    }

    @Test
    fun `analyst role cannot access audit logs while super admin can`() {
        val analystToken = signToken(sub = analystSub)
        mockMvc.perform(get("/api/v1/admin/audit-logs").header("Authorization", "Bearer $analystToken"))
            .andExpect(status().isForbidden)

        val superToken = signToken(sub = activeAdminSub)
        mockMvc.perform(get("/api/v1/admin/audit-logs").header("Authorization", "Bearer $superToken"))
            .andExpect(status().isOk)
    }

    @Test
    fun `supabase admin token cannot bypass mobile firebase authorization`() {
        val token = signToken()
        mockMvc.perform(get("/api/v1/mobile/ping-protected").header("Authorization", "Bearer $token"))
            .andExpect(status().isUnauthorized)
    }
}
