package com.iotabuild.campuscircle.voice.room.api

import com.iotabuild.campuscircle.voice.room.application.VoiceRoomService
import com.iotabuild.campuscircle.voice.room.dto.CreateVoiceRoomRequest
import com.iotabuild.campuscircle.voice.room.dto.UpdateVoiceRoomRequest
import com.iotabuild.campuscircle.voice.room.dto.VoiceRoomResponse
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.web.PageableDefault
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.security.Principal
import java.util.UUID

@RestController
@RequestMapping("/api/v1/voice/rooms")
class VoiceRoomController(
    private val voiceRoomService: VoiceRoomService
) {

    @PostMapping
    fun createRoom(
        principal: Principal,
        @RequestBody request: CreateVoiceRoomRequest
    ): ResponseEntity<VoiceRoomResponse> {
        val created = voiceRoomService.createRoom(principal.name, request)
        return ResponseEntity.status(HttpStatus.CREATED).body(created)
    }

    @GetMapping
    fun discoverRooms(
        principal: Principal,
        @RequestParam(required = false) search: String?,
        @PageableDefault(size = 20) pageable: Pageable
    ): ResponseEntity<Page<VoiceRoomResponse>> {
        return ResponseEntity.ok(voiceRoomService.discoverPublicRooms(principal.name, search, pageable))
    }

    @GetMapping("/search")
    fun searchRooms(
        principal: Principal,
        @RequestParam(name = "q", required = false) query: String?,
        @PageableDefault(size = 20) pageable: Pageable
    ): ResponseEntity<Page<VoiceRoomResponse>> {
        return ResponseEntity.ok(voiceRoomService.discoverPublicRooms(principal.name, query, pageable))
    }

    @GetMapping("/joined")
    fun listJoinedRooms(
        principal: Principal,
        @PageableDefault(size = 20) pageable: Pageable
    ): ResponseEntity<Page<VoiceRoomResponse>> {
        return ResponseEntity.ok(voiceRoomService.listJoinedRooms(principal.name, pageable))
    }

    @GetMapping("/created")
    fun listCreatedRooms(
        principal: Principal,
        @PageableDefault(size = 20) pageable: Pageable
    ): ResponseEntity<Page<VoiceRoomResponse>> {
        return ResponseEntity.ok(voiceRoomService.listCreatedRooms(principal.name, pageable))
    }

    @GetMapping("/{roomId}")
    fun getRoom(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<VoiceRoomResponse> {
        return ResponseEntity.ok(voiceRoomService.getRoom(principal.name, roomId))
    }

    @PatchMapping("/{roomId}")
    fun updateRoom(
        principal: Principal,
        @PathVariable roomId: UUID,
        @RequestBody request: UpdateVoiceRoomRequest
    ): ResponseEntity<VoiceRoomResponse> {
        return ResponseEntity.ok(voiceRoomService.updateRoom(principal.name, roomId, request))
    }

    @PostMapping("/{roomId}/end")
    fun endRoom(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<VoiceRoomResponse> {
        return ResponseEntity.ok(voiceRoomService.endRoom(principal.name, roomId))
    }

    @DeleteMapping("/{roomId}")
    fun softDeleteRoom(
        principal: Principal,
        @PathVariable roomId: UUID
    ): ResponseEntity<Void> {
        voiceRoomService.softDeleteRoom(principal.name, roomId)
        return ResponseEntity.noContent().build()
    }
}
