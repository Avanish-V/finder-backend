package com.iotabuild.campuscircle.notifications.email.presentation.controller

import com.iotabuild.campuscircle.admin.api.PagedResponse
import com.iotabuild.campuscircle.admin.audit.AdminAuditService
import com.iotabuild.campuscircle.admin.email.AdminEmailCampaignService
import com.iotabuild.campuscircle.admin.email.AdminEmailCampaignSummary
import com.iotabuild.campuscircle.admin.email.AdminEmailTemplateDto
import com.iotabuild.campuscircle.admin.email.UpsertEmailTemplateRequest
import com.iotabuild.campuscircle.admin.security.AdminPrincipal
import com.iotabuild.campuscircle.admin.security.AdminRole
import com.iotabuild.campuscircle.notifications.email.application.service.AdminEmailPreviewResult
import com.iotabuild.campuscircle.notifications.email.application.service.AdminEmailStatusResult
import com.iotabuild.campuscircle.notifications.email.application.service.AdminEmailSubmitResult
import com.iotabuild.campuscircle.notifications.email.application.service.SendTargetedAdminEmailUseCase
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

data class TargetedAdminEmailRequest(
    val targetUserIds: List<String>,
    val subject: String,
    val body: String,
    val requestId: String? = null
)

@RestController
@RequestMapping("/api/v1/admin/emails")
class AdminEmailController(
    private val sendTargetedAdminEmailUseCase: SendTargetedAdminEmailUseCase,
    private val campaignService: AdminEmailCampaignService? = null,
    private val auditService: AdminAuditService? = null
) {

    @PostMapping("/preview")
    fun preview(
        request: HttpServletRequest,
        @RequestBody body: TargetedAdminEmailRequest
    ): ResponseEntity<AdminEmailPreviewResult> {
        requireAdmin(request)
        return try {
            ResponseEntity.ok(
                sendTargetedAdminEmailUseCase.preview(
                    targetUserIds = body.targetUserIds,
                    subject = body.subject,
                    body = body.body
                )
            )
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }
    }

    @PostMapping("/send")
    fun send(
        request: HttpServletRequest,
        @RequestBody body: TargetedAdminEmailRequest
    ): ResponseEntity<AdminEmailSubmitResult> {
        val principal = requirePrincipal()
        val adminUid = principal.adminId.toString()
        return try {
            val result = sendTargetedAdminEmailUseCase.submit(
                adminUserId = adminUid,
                targetUserIds = body.targetUserIds,
                subject = body.subject,
                body = body.body,
                requestId = body.requestId
            )
            try {
                auditService?.recordAction(
                    principal = principal,
                    action = "ADMIN_BULK_EMAIL_SENT",
                    resourceType = "EMAIL_CAMPAIGN",
                    resourceId = result.auditId.toString(),
                    metadata = mapOf("queuedCount" to result.queuedCount)
                )
            } catch (_: Exception) {
                // ignore non-fatal audit logging failure
            }
            ResponseEntity.status(HttpStatus.ACCEPTED).body(result)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }
    }

    @GetMapping("/campaigns")
    fun campaigns(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<PagedResponse<AdminEmailCampaignSummary>> {
        requirePrincipal()
        val service = campaignService
            ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Campaign service unavailable")
        return ResponseEntity.ok(service.listCampaigns(page, size))
    }

    @GetMapping("/templates")
    fun listTemplates(): ResponseEntity<List<AdminEmailTemplateDto>> {
        requirePrincipal()
        val service = campaignService
            ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Campaign service unavailable")
        return ResponseEntity.ok(service.listTemplates())
    }

    @PostMapping("/templates")
    fun createTemplate(@RequestBody body: UpsertEmailTemplateRequest): ResponseEntity<AdminEmailTemplateDto> {
        val principal = requirePrincipal()
        val service = campaignService
            ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Campaign service unavailable")
        return try {
            ResponseEntity.status(HttpStatus.CREATED).body(service.createTemplate(principal.adminId, body))
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }
    }

    @PutMapping("/templates/{templateId}")
    fun updateTemplate(
        @PathVariable templateId: String,
        @RequestBody body: UpsertEmailTemplateRequest
    ): ResponseEntity<AdminEmailTemplateDto> {
        requirePrincipal()
        val service = campaignService
            ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Campaign service unavailable")
        val uuid = parseUuid(templateId, "templateId")
        return try {
            val updated = service.updateTemplate(uuid, body)
                ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Template not found")
            ResponseEntity.ok(updated)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }
    }

    @DeleteMapping("/templates/{templateId}")
    fun deleteTemplate(@PathVariable templateId: String): ResponseEntity<Map<String, Boolean>> {
        requirePrincipal()
        val service = campaignService
            ?: throw ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Campaign service unavailable")
        val uuid = parseUuid(templateId, "templateId")
        val deleted = service.deleteTemplate(uuid)
        if (!deleted) {
            throw ResponseStatusException(HttpStatus.NOT_FOUND, "Template not found")
        }
        return ResponseEntity.ok(mapOf("deleted" to true))
    }

    @GetMapping("/{auditId}")
    fun status(
        request: HttpServletRequest,
        @PathVariable auditId: String
    ): ResponseEntity<AdminEmailStatusResult> {
        requireAdmin(request)
        val uuid = parseUuid(auditId, "auditId")
        val result = sendTargetedAdminEmailUseCase.getStatus(uuid)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Admin email request not found")
        return ResponseEntity.ok(result)
    }

    private fun parseUuid(value: String, field: String): UUID {
        return try {
            UUID.fromString(value)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid $field")
        }
    }

    private fun requirePrincipal(): AdminPrincipal {
        val principal = SecurityContextHolder.getContext().authentication?.principal as? AdminPrincipal
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized")
        if (principal.role != AdminRole.SUPER_ADMIN && principal.role != AdminRole.ADMIN) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Admin privileges required")
        }
        return principal
    }

    private fun requireAdmin(request: HttpServletRequest): String {
        return requirePrincipal().adminId.toString()
    }
}
