package com.iotabuild.campuscircle.voice.moderation.api

import com.iotabuild.campuscircle.voice.moderation.application.VoiceModerationService
import com.iotabuild.campuscircle.voice.room.dto.BanParticipantRequest
import com.iotabuild.campuscircle.voice.room.dto.ReportParticipantRequest
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.security.Principal
import java.util.UUID

@RestController
@RequestMapping("/api/v1/voice/rooms/{roomId}")
class VoiceModerationController(
    private val moderationService: VoiceModerationService
) {

    @PostMapping("/participants/{userId}/approve")
    fun approveToStage(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String
    ): ResponseEntity<Void> {
        moderationService.approveToStage(principal.name, roomId, userId)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/participants/{userId}/move-to-waiting")
    fun moveToWaiting(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String
    ): ResponseEntity<Void> {
        moderationService.moveToWaiting(principal.name, roomId, userId)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/participants/{userId}/mute")
    fun muteParticipant(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String
    ): ResponseEntity<Void> {
        moderationService.setParticipantMuted(principal.name, roomId, userId, muted = true)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/participants/{userId}/unmute")
    fun unmuteParticipant(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String
    ): ResponseEntity<Void> {
        moderationService.setParticipantMuted(principal.name, roomId, userId, muted = false)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/participants/{userId}/kick")
    fun kickParticipant(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String
    ): ResponseEntity<Void> {
        moderationService.kickParticipant(principal.name, roomId, userId)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/participants/{userId}/ban")
    fun banParticipant(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String,
        @RequestBody(required = false) request: BanParticipantRequest?
    ): ResponseEntity<Void> {
        moderationService.banParticipant(principal.name, roomId, userId, request ?: BanParticipantRequest())
        return ResponseEntity.noContent().build()
    }

    @DeleteMapping("/bans/{userId}")
    fun unbanParticipant(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PathVariable userId: String
    ): ResponseEntity<Void> {
        moderationService.unbanParticipant(principal.name, roomId, userId)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/reports")
    fun reportParticipant(
        principal: Principal,
        @PathVariable roomId: UUID,
        @RequestBody request: ReportParticipantRequest
    ): ResponseEntity<Void> {
        moderationService.reportParticipant(principal.name, roomId, request)
        return ResponseEntity.status(HttpStatus.CREATED).build()
    }
}
