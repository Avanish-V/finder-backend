package com.iotabuild.campuscircle.admin.api

import com.iotabuild.campuscircle.admin.audit.AdminAuditService
import com.iotabuild.campuscircle.admin.repository.AdminMonitoringRepository
import com.iotabuild.campuscircle.admin.security.AdminPrincipal
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RestController
@RequestMapping("/api/v1/admin")
class AdminMonitoringController(
    private val repository: AdminMonitoringRepository,
    private val auditService: AdminAuditService
) {

    @GetMapping("/me")
    fun me(
        @AuthenticationPrincipal principal: AdminPrincipal,
        @RequestHeader("X-Correlation-Id", required = false) correlationId: String?
    ): ResponseEntity<AdminMeResponse> {
        try {
            auditService.recordAction(
                principal = principal,
                action = "ADMIN_SESSION_VERIFIED",
                resourceType = "ADMIN_SESSION",
                resourceId = principal.adminId.toString(),
                correlationId = correlationId
            )
        } catch (_: Exception) {
            // Do not fail /me if audit insert encounters a transient issue
        }

        return ResponseEntity.ok(
            AdminMeResponse(
                adminId = principal.adminId,
                supabaseUserId = principal.supabaseUserId,
                email = principal.email,
                role = principal.role.name,
                aal = principal.aal,
                permissions = principal.permissions()
            )
        )
    }

    @GetMapping("/dashboard/overview")
    fun dashboardOverview(
        @RequestParam(defaultValue = "30") windowDays: Int
    ): ResponseEntity<DashboardOverviewResponse> {
        return ResponseEntity.ok(repository.getOverview(windowDays))
    }

    @GetMapping("/dashboard/trends")
    fun dashboardTrends(
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
        @RequestParam(defaultValue = "day") interval: String
    ): ResponseEntity<DashboardTrendsResponse> {
        val today = LocalDate.now(ZoneOffset.UTC)
        val toDate = parseDateOrDefault(to, today)
        val fromDate = parseDateOrDefault(from, toDate.minusDays(29))
        return ResponseEntity.ok(repository.getTrends(fromDate, toDate, interval))
    }

    @GetMapping("/users")
    fun users(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) search: String?,
        @RequestParam(required = false) verified: Boolean?,
        @RequestParam(required = false) status: String?,
        @RequestParam(defaultValue = "aura_points") sort: String,
        @RequestParam(defaultValue = "desc") dir: String
    ): ResponseEntity<PagedResponse<AdminUserSummary>> {
        return ResponseEntity.ok(repository.listUsers(page, size, search, verified, status, sort, dir))
    }

    @GetMapping("/users/{userId}")
    fun userDetail(@PathVariable userId: String): ResponseEntity<AdminUserDetail> {
        val cleanId = userId.trim()
        if (cleanId.isEmpty() || cleanId.length > 255) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid userId")
        }
        val detail = repository.getUserDetail(cleanId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "User not found")
        return ResponseEntity.ok(detail)
    }

    @GetMapping("/users/{userId}/activity")
    fun userActivity(
        @PathVariable userId: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<PagedResponse<UserActivityItem>> {
        val cleanId = userId.trim()
        if (cleanId.isEmpty() || cleanId.length > 255) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid userId")
        }
        return ResponseEntity.ok(repository.listActivity(page, size, null, cleanId, null, null))
    }

    @GetMapping("/activity")
    fun platformActivity(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) eventType: String?,
        @RequestParam(required = false) userId: String?,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?
    ): ResponseEntity<PagedResponse<UserActivityItem>> {
        val fromInstant = parseInstantOrNull(from)
        val toInstant = parseInstantOrNull(to)
        return ResponseEntity.ok(repository.listActivity(page, size, eventType, userId, fromInstant, toInstant))
    }

    @GetMapping("/projects")
    fun projects(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) search: String?
    ): ResponseEntity<PagedResponse<AdminProjectItem>> {
        return ResponseEntity.ok(repository.listProjects(page, size, status, search))
    }

    @GetMapping("/opportunities")
    fun opportunities(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) active: Boolean?,
        @RequestParam(required = false) search: String?
    ): ResponseEntity<PagedResponse<AdminOpportunityItem>> {
        return ResponseEntity.ok(repository.listOpportunities(page, size, active, search))
    }

    @GetMapping("/applications")
    fun applications(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) search: String?
    ): ResponseEntity<PagedResponse<AdminApplicationItem>> {
        return ResponseEntity.ok(repository.listApplications(page, size, status, search))
    }

    @GetMapping("/analytics/engagement")
    fun engagementAnalytics(
        @RequestParam(defaultValue = "30") windowDays: Int
    ): ResponseEntity<EngagementAnalyticsResponse> {
        return ResponseEntity.ok(repository.getEngagementAnalytics(windowDays))
    }

    @GetMapping("/analytics/retention")
    fun retentionAnalytics(): ResponseEntity<RetentionAnalyticsResponse> {
        return ResponseEntity.ok(repository.getRetentionAnalytics())
    }

    @GetMapping("/audit-logs")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN', 'ADMIN')")
    fun auditLogs(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) action: String?
    ): ResponseEntity<PagedResponse<AdminAuditLogItem>> {
        return ResponseEntity.ok(auditService.listAuditLogs(page, size, action))
    }

    @GetMapping("/notifications/overview")
    fun notificationOverview(
        @RequestParam(defaultValue = "7") windowDays: Int
    ): ResponseEntity<AdminNotificationOverviewResponse> {
        return ResponseEntity.ok(repository.getNotificationOverview(windowDays))
    }

    @GetMapping("/notifications/deliveries")
    fun notificationDeliveries(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) eventType: String?,
        @RequestParam(required = false) search: String?
    ): ResponseEntity<PagedResponse<AdminPushDeliveryItem>> {
        return ResponseEntity.ok(repository.listPushDeliveries(page, size, status, eventType, search))
    }

    @GetMapping("/notifications/outbox")
    fun notificationOutbox(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) status: String?
    ): ResponseEntity<PagedResponse<AdminPushOutboxItem>> {
        return ResponseEntity.ok(repository.listPushOutbox(page, size, status))
    }

    @GetMapping("/notifications/devices")
    fun notificationDevices(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) active: Boolean?,
        @RequestParam(required = false) search: String?
    ): ResponseEntity<PagedResponse<AdminDeviceTokenItem>> {
        return ResponseEntity.ok(repository.listDeviceTokens(page, size, active, search))
    }

    private fun parseDateOrDefault(value: String?, default: LocalDate): LocalDate {
        if (value.isNullOrBlank()) return default
        return try {
            LocalDate.parse(value.trim())
        } catch (_: Exception) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid date format, expected YYYY-MM-DD")
        }
    }

    private fun parseInstantOrNull(value: String?): Instant? {
        if (value.isNullOrBlank()) return null
        return try {
            Instant.parse(value.trim())
        } catch (_: Exception) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid timestamp format, expected ISO-8601")
        }
    }
}
