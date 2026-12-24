package com.iotabuild.campuscircle.notifications.email.presentation.controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.notifications.email.application.service.AdminEmailPreviewResult
import com.iotabuild.campuscircle.notifications.email.application.service.AdminEmailStatusResult
import com.iotabuild.campuscircle.notifications.email.application.service.AdminEmailSubmitResult
import com.iotabuild.campuscircle.notifications.email.application.service.SendTargetedAdminEmailUseCase
import jakarta.servlet.http.HttpServletRequest
import org.springframework.beans.factory.annotation.Value
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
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
    @Value("\${collabit.admin.uids:}") configuredAdminUids: String
) {
    private val adminUidSet: Set<String> = (
        System.getenv("COLLABIT_ADMIN_UIDS")?.takeIf { it.isNotBlank() } ?: configuredAdminUids
    ).split(",")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .toSet()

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
        val adminUid = requireAdmin(request)
        return try {
            ResponseEntity.status(HttpStatus.ACCEPTED).body(
                sendTargetedAdminEmailUseCase.submit(
                    adminUserId = adminUid,
                    targetUserIds = body.targetUserIds,
                    subject = body.subject,
                    body = body.body,
                    requestId = body.requestId
                )
            )
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, ex.message)
        }
    }

    @GetMapping("/{auditId}")
    fun status(
        request: HttpServletRequest,
        @PathVariable auditId: String
    ): ResponseEntity<AdminEmailStatusResult> {
        requireAdmin(request)
        val uuid = try {
            UUID.fromString(auditId)
        } catch (ex: IllegalArgumentException) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid auditId")
        }
        val result = sendTargetedAdminEmailUseCase.getStatus(uuid)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Admin email request not found")
        return ResponseEntity.ok(result)
    }

    private fun requireAdmin(request: HttpServletRequest): String {
        val token = request.getAttribute("firebaseUser") as? FirebaseToken
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized")
        val hasAdminClaim = token.claims["admin"] == true
        val isConfiguredAdmin = token.uid in adminUidSet
        if (!hasAdminClaim && !isConfiguredAdmin) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "Admin privileges required")
        }
        return token.uid
    }
}
