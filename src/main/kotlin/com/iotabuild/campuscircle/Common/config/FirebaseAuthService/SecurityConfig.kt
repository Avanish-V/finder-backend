package com.iotabuild.campuscircle.Common.config.FirebaseAuthService

import com.iotabuild.campuscircle.admin.security.AdminSecurityProperties
import com.iotabuild.campuscircle.admin.security.AdminTokenFilter
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.core.annotation.Order
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity
import org.springframework.security.config.annotation.web.builders.HttpSecurity
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity
import org.springframework.security.config.http.SessionCreationPolicy
import org.springframework.security.web.SecurityFilterChain
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter
import org.springframework.web.cors.CorsConfiguration
import org.springframework.web.cors.CorsConfigurationSource
import org.springframework.web.cors.UrlBasedCorsConfigurationSource

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class SecurityConfig(
    private val firebaseTokenFilter: FirebaseTokenFilter,
    private val adminTokenFilter: AdminTokenFilter,
    private val adminSecurityProperties: AdminSecurityProperties
) {
    @Bean
    @Order(1)
    fun adminFilterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .securityMatcher("/api/v1/admin/**")
            .cors { it.configurationSource(adminCorsConfigurationSource()) }
            .csrf { it.disable() }
            .sessionManagement { it.sessionCreationPolicy(SessionCreationPolicy.STATELESS) }
            .headers { headers ->
                headers.frameOptions { it.deny() }
            }
            .exceptionHandling { ex ->
                ex.authenticationEntryPoint { _, response, _ ->
                    response.status = HttpServletResponse.SC_UNAUTHORIZED
                    response.contentType = MediaType.APPLICATION_JSON_VALUE
                    response.writer.write("""{"status":401,"error":"Unauthorized","message":"Unauthorized"}""")
                }
                ex.accessDeniedHandler { _, response, _ ->
                    response.status = HttpServletResponse.SC_FORBIDDEN
                    response.contentType = MediaType.APPLICATION_JSON_VALUE
                    response.writer.write("""{"status":403,"error":"Forbidden","message":"Access denied"}""")
                }
            }
            .authorizeHttpRequests {
                it.requestMatchers(HttpMethod.OPTIONS, "/api/v1/admin/**").permitAll()
                it.anyRequest().hasAnyRole("SUPER_ADMIN", "ADMIN", "ANALYST")
            }
            .addFilterBefore(adminTokenFilter, UsernamePasswordAuthenticationFilter::class.java)

        return http.build()
    }

    @Bean
    @Order(2)
    fun filterChain(http: HttpSecurity): SecurityFilterChain {
        http
            .cors { it.configurationSource(corsConfigurationSource()) }
            .csrf { it.disable() }
            .authorizeHttpRequests {
                // Allow all OPTIONS preflight requests
                it.requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()

                // Health check and monitoring endpoints (must be first)
                it.requestMatchers("/ping", "/health", "/api/ping", "/api/test", "/ws/**", "/error").permitAll()

                // LiveKit webhooks and EventBridge reconciliation (each enforces its own cryptographic/secret auth)
                it.requestMatchers("/api/v1/webhooks/livekit", "/api/v1/voice/reconcile").permitAll()

                // Public endpoints
                it.requestMatchers("/api/v1/users/view/**").permitAll()
                it.requestMatchers(
                    "/api/v1/users/match-preferences",
                    "/api/v1/users/preferences",
                    "/api/v1/users/goals",
                    "/api/v1/users/profile-goals",
                    "/api/v1/users/collaboration-goals",
                    "/api/v1/users/intents",
                    "/api/v1/users/looking-for"
                ).permitAll()
                
                // Aura endpoints - all require authentication
                it.requestMatchers(
                    "/api/v1/aura/**",
                    "/api/daily-open",
                    "/api/summary",
                    "/api/users/*/aura"
                ).authenticated()
                
                // Everything else requires authentication
                it.anyRequest().authenticated()
            }
            .addFilterBefore(firebaseTokenFilter, UsernamePasswordAuthenticationFilter::class.java)

        return http.build()
    }

    @Bean
    fun corsConfigurationSource(): CorsConfigurationSource {
        val configuration = CorsConfiguration()
        configuration.allowedOriginPatterns = listOf("*")
        configuration.allowedMethods = listOf(
            "GET",
            "POST",
            "PUT",
            "PATCH",
            "DELETE",
            "OPTIONS"
        )
        configuration.allowedHeaders = listOf("*")
        configuration.allowCredentials = true

        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/**", configuration)
        }
    }

    fun adminCorsConfigurationSource(): CorsConfigurationSource {
        val configuration = CorsConfiguration()
        configuration.allowedOrigins = adminSecurityProperties.resolvedAllowedOrigins()
        configuration.allowedMethods = listOf("GET", "POST", "PUT", "DELETE", "OPTIONS")
        configuration.allowedHeaders = listOf("Authorization", "Content-Type", "X-Correlation-Id")
        configuration.allowCredentials = false
        configuration.maxAge = 3600L

        return UrlBasedCorsConfigurationSource().apply {
            registerCorsConfiguration("/api/v1/admin/**", configuration)
        }
    }
}
