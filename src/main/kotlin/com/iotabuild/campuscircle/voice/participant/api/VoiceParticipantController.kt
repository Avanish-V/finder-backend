package com.iotabuild.campuscircle.voice.participant.api

import com.iotabuild.campuscircle.voice.participant.application.VoiceParticipantService
import com.iotabuild.campuscircle.voice.room.dto.JoinVoiceRoomResponse
import com.iotabuild.campuscircle.voice.room.dto.ReactionRequest
import com.iotabuild.campuscircle.voice.room.dto.VoiceParticipantResponse
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.web.PageableDefault
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.security.Principal
import java.util.UUID

@RestController
@RequestMapping("/api/v1/voice/rooms/{roomId}")
class VoiceParticipantController(
    private val participantService: VoiceParticipantService
) {

    @PostMapping("/join")
    fun joinRoom(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<JoinVoiceRoomResponse> {
        return ResponseEntity.ok(participantService.joinRoom(principal.name, roomId))
    }

    @PostMapping("/leave")
    fun leaveRoom(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<Void> {
        participantService.leaveRoom(principal.name, roomId)
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/participants")
    fun listParticipants(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PageableDefault(size = 20) pageable: Pageable
    ): ResponseEntity<Page<VoiceParticipantResponse>> {
        return ResponseEntity.ok(participantService.listParticipants(principal.name, roomId, pageable))
    }

    @GetMapping("/members")
    fun listMembers(
        principal: Principal,
        @PathVariable roomId: UUID,
        @PageableDefault(size = 20) pageable: Pageable
    ): ResponseEntity<Page<VoiceParticipantResponse>> {
        return ResponseEntity.ok(participantService.listParticipants(principal.name, roomId, pageable))
    }

    @PostMapping("/token/refresh")
    fun refreshToken(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<JoinVoiceRoomResponse> {
        return ResponseEntity.ok(participantService.refreshToken(principal.name, roomId))
    }

    @PostMapping("/raise-hand")
    fun raiseHand(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<Void> {
        participantService.setHandRaised(principal.name, roomId, raised = true)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/lower-hand")
    fun lowerHand(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<Void> {
        participantService.setHandRaised(principal.name, roomId, raised = false)
        return ResponseEntity.noContent().build()
    }

    @PostMapping("/reactions")
    fun sendReaction(
        principal: Principal,
        @PathVariable roomId: UUID,
        @RequestBody request: ReactionRequest
    ): ResponseEntity<Void> {
        participantService.sendReaction(principal.name, roomId, request.emoji)
        return ResponseEntity.noContent().build()
    }
}
