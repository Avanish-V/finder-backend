package com.iotabuild.campuscircle.CollabService.Controller

import com.iotabuild.campuscircle.CollabService.Models.CreateRecruitmentRoleRequest
import com.iotabuild.campuscircle.CollabService.Models.RecruitmentRoleResponse
import com.iotabuild.campuscircle.CollabService.Models.UpdateRecruitmentRoleRequest
import com.iotabuild.campuscircle.CollabService.Service.RecruitmentRoleService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import java.util.UUID

@RestController
@RequestMapping("/api/v1/collab/{collabId}/recruitment-roles")
class RecruitmentRoleController(
    private val recruitmentRoleService: RecruitmentRoleService
) {

    @PostMapping
    fun createRole(
        @PathVariable collabId: String,
        @RequestBody request: CreateRecruitmentRoleRequest,
        authentication: Authentication
    ): ResponseEntity<RecruitmentRoleResponse> {
        val userId = authentication.name
        val role = recruitmentRoleService.createRole(UUID.fromString(collabId), request, userId)
        return ResponseEntity.status(HttpStatus.CREATED).body(role)
    }

    @GetMapping
    fun getRolesByCollab(@PathVariable collabId: String): ResponseEntity<List<RecruitmentRoleResponse>> {
        val roles = recruitmentRoleService.getRolesByCollab(UUID.fromString(collabId))
        return ResponseEntity.ok(roles)
    }

    @GetMapping("/{roleId}")
    fun getRoleById(
        @PathVariable collabId: String,
        @PathVariable roleId: String
    ): ResponseEntity<RecruitmentRoleResponse> {
        val role = recruitmentRoleService.getRoleById(UUID.fromString(roleId), UUID.fromString(collabId))
        return ResponseEntity.ok(role)
    }

    @PutMapping("/{roleId}")
    fun updateRole(
        @PathVariable collabId: String,
        @PathVariable roleId: String,
        @RequestBody request: UpdateRecruitmentRoleRequest,
        authentication: Authentication
    ): ResponseEntity<RecruitmentRoleResponse> {
        val userId = authentication.name
        val role = recruitmentRoleService.updateRole(
            UUID.fromString(roleId),
            UUID.fromString(collabId),
            request,
            userId
        )
        return ResponseEntity.ok(role)
    }

    @DeleteMapping("/{roleId}")
    fun deleteRole(
        @PathVariable collabId: String,
        @PathVariable roleId: String,
        authentication: Authentication
    ): ResponseEntity<Void> {
        val userId = authentication.name
        recruitmentRoleService.deleteRole(UUID.fromString(roleId), UUID.fromString(collabId), userId)
        return ResponseEntity.noContent().build()
    }
}
