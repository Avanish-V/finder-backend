package com.iotabuild.campuscircle.CollabService.Controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.CollabService.Models.*
import com.iotabuild.campuscircle.CollabService.Service.CollabService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.domain.Page
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/collabs")
class CollabController(
    private val collabService: CollabService
) {

    private fun getUserId(request: HttpServletRequest): String {
        val firebaseToken = request.getAttribute("firebaseUser") as FirebaseToken
        return firebaseToken.uid
    }

    @PostMapping
    fun createCollab(
        request: HttpServletRequest,
        @RequestBody createRequest: CreateCollabRequest
    ): ResponseEntity<CollabResponse> {
        val response = collabService.createCollab(createRequest, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @GetMapping
    fun getCollabs(
        request: HttpServletRequest,
        @RequestParam(required = false, defaultValue = "Explore") tab: String,
        @RequestParam(required = false, defaultValue = "All") type: String,
        @RequestParam(required = false, defaultValue = "") q: String,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int
    ): ResponseEntity<Page<CollabResponse>> {
        val collabs = collabService.getCollabs(type, q, page, size, getUserId(request))
        return ResponseEntity.ok(collabs)
    }

    @GetMapping("/user")
    fun getCollabsForUser(
        request: HttpServletRequest,
        @RequestParam(required = false) userId: String?
    ): ResponseEntity<List<CollabResponse>> {
        val currentUserId = getUserId(request)
        val targetUserId = userId ?: currentUserId
        val response = collabService.getAllCollabsByUserId(targetUserId, currentUserId)
        return ResponseEntity.ok(response)
    }

    @GetMapping("/joined")
    fun getJoinedCollabsForUser(
        request: HttpServletRequest,
        @RequestParam(required = false) userId: String?
    ): ResponseEntity<List<CollabResponse>> {
        val currentUserId = getUserId(request)
        val targetUserId = userId ?: currentUserId
        val response = collabService.getJoinedCollabsByUserId(targetUserId, currentUserId)
        return ResponseEntity.ok(response)
    }

    @GetMapping("/{id}")
    fun getCollabById(
        request: HttpServletRequest,
        @PathVariable id: UUID
    ): ResponseEntity<CollabResponse> {
        val response = collabService.getCollabById(id, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @DeleteMapping("/{id}")
    fun deleteCollab(
        request: HttpServletRequest,
        @PathVariable id: UUID
    ): ResponseEntity<Map<String, String>> {
        collabService.deleteCollab(id, getUserId(request))
        return ResponseEntity.ok(mapOf("status" to "DELETED"))
    }

    @PatchMapping("/{id}")
    fun updateCollab(
        request: HttpServletRequest,
        @PathVariable id: UUID,
        @RequestBody updateRequest: UpdateCollabRequest
    ): ResponseEntity<CollabResponse> {
        val response = collabService.updateCollab(id, updateRequest, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @PatchMapping("/{id}/status")
    fun updateProjectStatus(
        request: HttpServletRequest,
        @PathVariable id: UUID,
        @RequestParam(required = false) status: ProjectStatus?,
        @RequestBody(required = false) body: UpdateProjectStatusRequest?
    ): ResponseEntity<CollabResponse> {
        val finalStatus = status ?: body?.status ?: ProjectStatus.LOOKING
        val response = collabService.updateProjectStatus(id, finalStatus, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @PostMapping("/{id}/connect")
    fun connectToCollab(
        request: HttpServletRequest,
        @PathVariable id: UUID,
        @RequestParam(required = false) roleId: String?
    ): ResponseEntity<CollabRequestStatus> {
        val response = collabService.connectToCollab(id, getUserId(request), roleId)
        return ResponseEntity.ok(response)
    }

    @GetMapping("/{id}/requests")
    fun getRequests(
        request: HttpServletRequest,
        @PathVariable id: UUID
    ): ResponseEntity<List<CollabConnectRequestResponse>> {
        val response = collabService.getRequestsForCollab(id, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @GetMapping("has-requested")
    fun hasRequested(
        request: HttpServletRequest,
        @RequestParam collabId: UUID
    ): ResponseEntity<CollabRequestStatus> {
        val response = collabService.hasAlreadyApplied(collabId, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @PatchMapping("/requests/{requestId}")
    fun updateRequestStatus(
        request: HttpServletRequest,
        @PathVariable requestId: UUID,
        @RequestParam status: CollabRequestStatus
    ): ResponseEntity<CollabRequestStatus> {
        val response = collabService.updateRequestStatus(requestId, status, getUserId(request))
        return ResponseEntity.ok(response)
    }

    @GetMapping("/{id}/members")
    fun getCollabMembers(
        @PathVariable id: UUID
    ): ResponseEntity<List<CollabMemberResponse>> {
        val response = collabService.getMembersForCollab(id)
        return ResponseEntity.ok(response)
    }

    @PutMapping("/{id}/upvote")
    fun upvoteProject(
        request: HttpServletRequest,
        @PathVariable id: UUID
    ): ResponseEntity<Map<String, Any>> {
        val result = collabService.upvoteProject(id, getUserId(request))
        return ResponseEntity.ok(mapOf(
            "success" to true,
            "upvoteCount" to result.upvoteCount,
            "hasUpvoted" to result.hasUpvoted
        ))
    }

    @DeleteMapping("/{id}/upvote")
    fun removeUpvote(
        request: HttpServletRequest,
        @PathVariable id: UUID
    ): ResponseEntity<Map<String, Any>> {
        val result = collabService.removeUpvote(id, getUserId(request))
        return ResponseEntity.ok(mapOf(
            "success" to true,
            "upvoteCount" to result.upvoteCount,
            "hasUpvoted" to result.hasUpvoted
        ))
    }

    @DeleteMapping("/{id}/members/{memberUserId}")
    fun removeMember(
        request: HttpServletRequest,
        @PathVariable id: UUID,
        @PathVariable memberUserId: String
    ): ResponseEntity<Map<String, String>> {
        val removed = collabService.removeMemberFromCollab(id, memberUserId, getUserId(request))
        return ResponseEntity.ok(mapOf("status" to if (removed) "REMOVED" else "NOT_FOUND"))
    }
}
