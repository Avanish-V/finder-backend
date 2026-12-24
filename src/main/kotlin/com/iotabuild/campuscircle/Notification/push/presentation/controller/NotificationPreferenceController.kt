package com.iotabuild.campuscircle.notifications.push.presentation.controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import com.iotabuild.campuscircle.notifications.push.domain.model.NotificationPreferences
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

data class UpdateNotificationPreferencesRequest(
    val pushEnabled: Boolean? = null,
    val chatPushEnabled: Boolean? = null,
    val matchPushEnabled: Boolean? = null,
    val collabPushEnabled: Boolean? = null,
    val feedPushEnabled: Boolean? = null,
    val swipeNoteEmailEnabled: Boolean? = null
)

@RestController
@RequestMapping("/api/v1/notifications/preferences")
class NotificationPreferenceController(
    private val preferencePort: NotificationPreferencePort
) {

    @GetMapping
    fun getMyPreferences(request: HttpServletRequest): ResponseEntity<NotificationPreferences> {
        val uid = extractUid(request)
        return ResponseEntity.ok(preferencePort.getOrDefault(uid))
    }

    @PutMapping
    fun updateMyPreferences(
        request: HttpServletRequest,
        @RequestBody body: UpdateNotificationPreferencesRequest
    ): ResponseEntity<NotificationPreferences> {
        val uid = extractUid(request)
        val current = preferencePort.getOrDefault(uid)
        val updated = current.copy(
            pushEnabled = body.pushEnabled ?: current.pushEnabled,
            chatPushEnabled = body.chatPushEnabled ?: current.chatPushEnabled,
            matchPushEnabled = body.matchPushEnabled ?: current.matchPushEnabled,
            collabPushEnabled = body.collabPushEnabled ?: current.collabPushEnabled,
            feedPushEnabled = body.feedPushEnabled ?: current.feedPushEnabled,
            swipeNoteEmailEnabled = body.swipeNoteEmailEnabled ?: current.swipeNoteEmailEnabled
        )
        return ResponseEntity.ok(preferencePort.upsert(updated))
    }

    private fun extractUid(request: HttpServletRequest): String {
        val token = request.getAttribute("firebaseUser") as? FirebaseToken
            ?: throw ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized")
        return token.uid
    }
}
