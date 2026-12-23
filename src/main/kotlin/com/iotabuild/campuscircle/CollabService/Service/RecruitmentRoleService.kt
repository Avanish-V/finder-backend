package com.iotabuild.campuscircle.CollabService.Service

import com.iotabuild.campuscircle.CollabService.Exceptions.CollabNotFoundException
import com.iotabuild.campuscircle.CollabService.Exceptions.UnauthorizedCollabException
import com.iotabuild.campuscircle.CollabService.Models.*
import com.iotabuild.campuscircle.CollabService.Repository.CollabConnectRequestRepository
import com.iotabuild.campuscircle.CollabService.Repository.CollabRepository
import com.iotabuild.campuscircle.CollabService.Repository.RecruitmentRoleRepository
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

@Service
class RecruitmentRoleService(
    private val recruitmentRoleRepository: RecruitmentRoleRepository,
    private val collabRepository: CollabRepository,
    private val connectRequestRepository: CollabConnectRequestRepository
) {

    @Transactional
    fun createRole(collabId: UUID, request: CreateRecruitmentRoleRequest, userId: String): RecruitmentRoleResponse {
        val collab = collabRepository.findById(collabId).orElseThrow {
            CollabNotFoundException("Project not found")
        }

        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("Only the project creator can add recruitment roles")
        }

        if (request.roleTitle.isBlank() || request.roleTitle.length > 100) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Role title must be between 1 and 100 characters")
        }

        if (request.roleDescription.isBlank() || request.roleDescription.length > 1000) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Role description must be between 1 and 1000 characters")
        }

        val role = RecruitmentRole(
            collabId = collabId,
            roleTitle = request.roleTitle.trim(),
            roleDescription = request.roleDescription.trim(),
            requiredSkills = request.requiredSkills,
            isActive = true,
            createdAt = LocalDateTime.now()
        )

        val saved = recruitmentRoleRepository.save(role)
        return toResponse(saved, 0)
    }

    fun getRolesByCollab(collabId: UUID): List<RecruitmentRoleResponse> {
        if (!collabRepository.existsById(collabId)) {
            throw CollabNotFoundException("Project not found")
        }

        val roles = recruitmentRoleRepository.findAllByCollabIdAndIsActiveTrue(collabId)
        
        return roles.map { role ->
            val applicationsCount = connectRequestRepository
                .findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.PENDING, CollabRequestStatus.ACCEPTED))
                .count { it.roleId == role.id.toString() }
            toResponse(role, applicationsCount)
        }
    }

    fun getRoleById(roleId: UUID, collabId: UUID): RecruitmentRoleResponse {
        val role = recruitmentRoleRepository.findByIdAndCollabId(roleId, collabId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found")

        val applicationsCount = connectRequestRepository
            .findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.PENDING, CollabRequestStatus.ACCEPTED))
            .count { it.roleId == roleId.toString() }

        return toResponse(role, applicationsCount)
    }

    @Transactional
    fun updateRole(roleId: UUID, collabId: UUID, request: UpdateRecruitmentRoleRequest, userId: String): RecruitmentRoleResponse {
        val collab = collabRepository.findById(collabId).orElseThrow {
            CollabNotFoundException("Project not found")
        }

        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("Only the project creator can update recruitment roles")
        }

        val role = recruitmentRoleRepository.findByIdAndCollabId(roleId, collabId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found")

        request.roleTitle?.let {
            if (it.isBlank() || it.length > 100) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Role title must be between 1 and 100 characters")
            }
            role.roleTitle = it.trim()
        }

        request.roleDescription?.let {
            if (it.isBlank() || it.length > 1000) {
                throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Role description must be between 1 and 1000 characters")
            }
            role.roleDescription = it.trim()
        }

        request.requiredSkills?.let {
            role.requiredSkills = it
        }

        role.updatedAt = LocalDateTime.now()
        val updated = recruitmentRoleRepository.save(role)

        val applicationsCount = connectRequestRepository
            .findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.PENDING, CollabRequestStatus.ACCEPTED))
            .count { it.roleId == roleId.toString() }

        return toResponse(updated, applicationsCount)
    }

    @Transactional
    fun deleteRole(roleId: UUID, collabId: UUID, userId: String) {
        val collab = collabRepository.findById(collabId).orElseThrow {
            CollabNotFoundException("Project not found")
        }

        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("Only the project creator can delete recruitment roles")
        }

        val role = recruitmentRoleRepository.findByIdAndCollabId(roleId, collabId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Role not found")

        // Soft delete - keep history of applications
        role.isActive = false
        role.updatedAt = LocalDateTime.now()
        recruitmentRoleRepository.save(role)
    }

    private fun toResponse(role: RecruitmentRole, applicationsCount: Int): RecruitmentRoleResponse {
        return RecruitmentRoleResponse(
            id = role.id?.toString() ?: "",
            collabId = role.collabId.toString(),
            roleTitle = role.roleTitle,
            roleDescription = role.roleDescription,
            requiredSkills = role.requiredSkills,
            isActive = role.isActive,
            createdAt = formatTimeAgo(role.createdAt),
            applicationsCount = applicationsCount
        )
    }

    private fun formatTimeAgo(dateTime: LocalDateTime): String {
        val duration = Duration.between(dateTime, LocalDateTime.now())
        return when {
            duration.toMinutes() < 1 -> "Just now"
            duration.toHours() < 1 -> "${duration.toMinutes()}m ago"
            duration.toDays() < 1 -> "${duration.toHours()}h ago"
            duration.toDays() < 7 -> "${duration.toDays()}d ago"
            else -> "${duration.toDays() / 7}w ago"
        }
    }
}
