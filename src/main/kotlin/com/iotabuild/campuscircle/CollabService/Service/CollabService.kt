package com.iotabuild.campuscircle.CollabService.Service

import com.iotabuild.campuscircle.CollabService.Exceptions.CollabNotFoundException
import com.iotabuild.campuscircle.CollabService.Exceptions.UnauthorizedCollabException
import com.iotabuild.campuscircle.CollabService.Models.*
import com.iotabuild.campuscircle.CollabService.Repository.CollabConnectRequestRepository
import com.iotabuild.campuscircle.CollabService.Repository.CollabRepository
import com.iotabuild.campuscircle.CollabService.Repository.ProjectUpvoteRepository
import com.iotabuild.campuscircle.Notification.event.CollabJoinRequestEvent
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.Duration
import java.time.LocalDateTime
import java.util.UUID

@Service
class CollabService(
    private val collabRepository: CollabRepository,
    private val userRepository: UserRepository,
    private val collabConnectRequestRepository: CollabConnectRequestRepository,
    private val projectUpvoteRepository: ProjectUpvoteRepository,
    private val publisher: ApplicationEventPublisher
) {

    fun createCollab(request: CreateCollabRequest, userId: String): CollabResponse {
        val user = userRepository.findById(userId).orElseThrow {
            ResponseStatusException(HttpStatus.NOT_FOUND, "User not found")
        }

        val rolesList = request.roles.toMutableList()
        val requirementsList = if (request.requirements.isNotEmpty()) {
            request.requirements.toMutableList()
        } else {
            rolesList.flatMap { listOf(it.roleName, it.description) }
                .distinct()
                .filter { it.isNotBlank() }
                .toMutableList()
        }

        val participantsNeeded = if (request.participantsNeeded != null && request.participantsNeeded > 0) {
            request.participantsNeeded
        } else if (rolesList.isNotEmpty()) {
            rolesList.size
        } else {
            1
        }

        val entity = CollabEntity(
            title = request.title,
            description = request.description,
            collabType = request.collabType,
            author = user,
            roles = rolesList,
            skills = request.skills,
            status = request.status ?: ProjectStatus.LOOKING,
            participantsNeeded = participantsNeeded,
            deadline = request.deadline ?: 0L,
            projectUrl = request.projectUrl,
            logoUrl = request.logoUrl,
            coverImageUrl = request.coverImageUrl
        )

        val saved = collabRepository.save(entity)
        return toResponse(saved, userId, emptyList())
    }

    fun getAllCollabsByUserId(userId: String, requestUserId: String): List<CollabResponse> {
        val collabs = collabRepository.findAllByAuthorUidOrderByCreatedAtDesc(userId)
        val collabIds = collabs.mapNotNull { it.id }
        val acceptedMap = getAcceptedRequestsMap(collabIds)
        val upvoteInfo = getUpvoteInfo(collabIds, requestUserId)
        return collabs.map { collab ->
            val upvoteData = upvoteInfo[collab.id] ?: Pair(0L, false)
            toResponse(collab, requestUserId, acceptedMap[collab.id] ?: emptyList(), upvoteData.first, upvoteData.second)
        }
    }

    fun getJoinedCollabsByUserId(userId: String, requestUserId: String): List<CollabResponse> {
        val acceptedRequests = collabConnectRequestRepository.findAllBySenderUidAndStatus(userId, CollabRequestStatus.ACCEPTED)
        val collabIds = acceptedRequests.mapNotNull { it.collab.id }
        val collabs = collabRepository.findAllById(collabIds)
        val acceptedMap = getAcceptedRequestsMap(collabIds)
        val upvoteInfo = getUpvoteInfo(collabIds, requestUserId)
        return collabs.sortedByDescending { it.createdAt }.map { collab ->
            val upvoteData = upvoteInfo[collab.id] ?: Pair(0L, false)
            toResponse(collab, requestUserId, acceptedMap[collab.id] ?: emptyList(), upvoteData.first, upvoteData.second)
        }
    }

    fun getCollabs(type: String, query: String, page: Int, size: Int, userId: String): Page<CollabResponse> {
        val pageable = PageRequest.of(page, size)
        
        // Try to parse as ProjectStatus enum
        val statusFilter = try {
            if (!type.equals("All", ignoreCase = true)) {
                ProjectStatus.valueOf(type.uppercase())
            } else null
        } catch (e: IllegalArgumentException) {
            null
        }
        
        val pageCollabs = when {
            query.isNotBlank() -> {
                // Search mode: query by title or skills
                if (statusFilter != null) {
                    // Search with status filter
                    collabRepository.searchCollabsByStatus(statusFilter.name, query.trim(), pageable)
                } else if (type.equals("All", ignoreCase = true)) {
                    // Search all
                    collabRepository.searchCollabs(query.trim(), pageable)
                } else {
                    // Search by collab type (HACKATHON, COBUILDER, etc.)
                    collabRepository.searchCollabsByType(type, query.trim(), pageable)
                }
            }
            type.equals("All", ignoreCase = true) -> {
                // Normal listing without search
                collabRepository.findAllByOrderByCreatedAtDesc(pageable)
            }
            statusFilter != null -> {
                // Filter by status (LIVE, LOOKING, DEVELOPING)
                collabRepository.findByStatusOrderByCreatedAtDesc(statusFilter, pageable)
            }
            else -> {
                // Filter by collab type (HACKATHON, COBUILDER, etc.)
                collabRepository.findByCollabTypeOrderByCreatedAtDesc(type, pageable)
            }
        }
        
        val collabIds = pageCollabs.content.mapNotNull { it.id }
        val acceptedMap = getAcceptedRequestsMap(collabIds)
        val upvoteInfo = getUpvoteInfo(collabIds, userId)
        
        return pageCollabs.map { collab ->
            val upvoteData = upvoteInfo[collab.id] ?: Pair(0L, false)
            toResponse(collab, userId, acceptedMap[collab.id] ?: emptyList(), upvoteData.first, upvoteData.second)
        }
    }

    fun getCollabById(collabId: UUID, userId: String): CollabResponse {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        val acceptedRequests = collabConnectRequestRepository.findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.ACCEPTED))
        val upvoteCount = projectUpvoteRepository.countByProjectId(collabId)
        val hasUpvoted = projectUpvoteRepository.findByProjectIdAndUserUid(collabId, userId) != null
        return toResponse(collab, userId, acceptedRequests, upvoteCount, hasUpvoted)
    }

    @Transactional
    fun updateProjectStatus(collabId: UUID, status: ProjectStatus, userId: String): CollabResponse {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("You are not authorized to update this collab project status")
        }
        collab.status = status
        val saved = collabRepository.save(collab)
        val accepted = collabConnectRequestRepository.findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.ACCEPTED))
        val upvoteCount = projectUpvoteRepository.countByProjectId(collabId)
        val hasUpvoted = projectUpvoteRepository.findByProjectIdAndUserUid(collabId, userId) != null
        return toResponse(saved, userId, accepted, upvoteCount, hasUpvoted)
    }

    @Transactional
    fun deleteCollab(collabId: UUID, userId: String) {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("You are not authorized to delete this collab post")
        }
        collabRepository.delete(collab)
    }

    @Transactional
    fun updateCollab(collabId: UUID, request: UpdateCollabRequest, userId: String): CollabResponse {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("You are not authorized to edit this collab post")
        }

        request.title?.let { collab.title = it }
        request.description?.let { collab.description = it }
        request.collabType?.let { collab.collabType = it }
        request.projectUrl?.let { collab.projectUrl = it }
        request.logoUrl?.let { collab.logoUrl = it }
        request.coverImageUrl?.let { collab.coverImageUrl = it }
        request.status?.let { collab.status = it }
        request.deadline?.let { collab.deadline = it }
        request.participantsNeeded?.let { collab.participantsNeeded = it }
        request.roles?.let { collab.roles = it }
        request.skills?.let { collab.skills = it }

        val saved = collabRepository.save(collab)
        val accepted = collabConnectRequestRepository.findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.ACCEPTED))
        val upvoteCount = projectUpvoteRepository.countByProjectId(collabId)
        val hasUpvoted = projectUpvoteRepository.findByProjectIdAndUserUid(collabId, userId) != null
        return toResponse(saved, userId, accepted, upvoteCount, hasUpvoted)
    }

    @Transactional
    fun connectToCollab(collabId: UUID, userId: String, roleId: String? = null): CollabRequestStatus {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        val user = userRepository.findById(userId).orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND, "User not found") }

        // Check if user is project creator
        if (collab.author.uid == userId) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "You cannot apply to your own project")
        }

        // Check if user has already applied for this role
        val existing = if (roleId != null) {
            collabConnectRequestRepository.findByCollabIdAndSenderUidAndRoleId(collabId, userId, roleId)
        } else {
            collabConnectRequestRepository.findByCollabIdAndSenderUid(collabId, userId)
        }

        if (existing != null) {
            return existing.status
        }

        val request = CollabConnectRequest(
            collab = collab,
            sender = user,
            roleId = roleId,
            status = CollabRequestStatus.PENDING
        )
        val saved = collabConnectRequestRepository.save(request)

        if (collab.author.uid != userId) {
            publisher.publishEvent(CollabJoinRequestEvent(collab.author.uid, userId, collabId, collab.title))
        }

        return saved.status
    }

    fun getRequestsForCollab(collabId: UUID, userId: String): List<CollabConnectRequestResponse> {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        if (collab.author.uid != userId) {
            throw UnauthorizedCollabException("You are not authorized to view requests for this collab")
        }
        return collabConnectRequestRepository.findAllByCollabIdAndStatusIn(
            collabId,
            listOf(CollabRequestStatus.ACCEPTED, CollabRequestStatus.PENDING)
        ).map { toResponse(it) }
    }

    @Transactional
    fun updateRequestStatus(requestId: UUID, status: CollabRequestStatus, userId: String): CollabRequestStatus {
        val request = collabConnectRequestRepository.findById(requestId).orElseThrow { ResponseStatusException(HttpStatus.NOT_FOUND, "Request not found") }
        if (request.collab.author.uid != userId) {
            throw UnauthorizedCollabException("You are not authorized to update this request")
        }
        request.status = status
        val saved = collabConnectRequestRepository.save(request)
        return saved.status
    }

    fun hasAlreadyApplied(collabId: UUID, userId: String): CollabRequestStatus {
        val hasRequested = collabConnectRequestRepository.findByCollabIdAndSenderUid(collabId, userId)
        return hasRequested?.status ?: CollabRequestStatus.NOT_REQUESTED
    }

    fun getMembersForCollab(collabId: UUID): List<CollabMemberResponse> {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        val members = mutableListOf<CollabMemberResponse>()

        members.add(
            CollabMemberResponse(
                userId = collab.author.uid,
                name = collab.author.name.ifBlank { "Unknown User" },
                image = collab.author.image,
                tagline = collab.author.tagline,
                role = "Project Lead",
                isLead = true,
                joinedAt = formatTimeAgo(collab.createdAt)
            )
        )

        val acceptedRequests = collabConnectRequestRepository.findAllByCollabIdAndStatusIn(collabId, listOf(CollabRequestStatus.ACCEPTED))
        for (req in acceptedRequests) {
            members.add(
                CollabMemberResponse(
                    userId = req.sender.uid,
                    name = req.sender.name.ifBlank { "Unknown User" },
                    image = req.sender.image,
                    tagline = req.sender.tagline,
                    role = "Member",
                    isLead = false,
                    joinedAt = formatTimeAgo(req.createdAt)
                )
            )
        }

        return members
    }

    @Transactional
    fun removeMemberFromCollab(collabId: UUID, memberUserId: String, userId: String): Boolean {
        val collab = collabRepository.findById(collabId).orElseThrow { CollabNotFoundException("Collab not found") }
        if (collab.author.uid != userId && memberUserId != userId) {
            throw UnauthorizedCollabException("You are not authorized to remove members from this collab")
        }
        val request = collabConnectRequestRepository.findByCollabIdAndSenderUid(collabId, memberUserId)
            ?: return false
        collabConnectRequestRepository.delete(request)
        return true
    }

    private fun getAcceptedRequestsMap(collabIds: List<UUID>): Map<UUID, List<CollabConnectRequest>> {
        if (collabIds.isEmpty()) return emptyMap()
        val allAccepted = collabConnectRequestRepository.findAllByCollabIdInAndStatus(collabIds, CollabRequestStatus.ACCEPTED)
        return allAccepted.groupBy { requireNotNull(it.collab.id) }
    }

    private fun toResponse(req: CollabConnectRequest): CollabConnectRequestResponse {
        // Find the role name from the collab's roles list
        val roleName = req.roleId?.let { roleId ->
            req.collab.roles.find { it.id == roleId }?.roleName
        }

        return CollabConnectRequestResponse(
            id = req.id?.toString() ?: "",
            senderId = req.sender.uid,
            senderName = req.sender.name,
            senderImage = req.sender.image,
            tagline = req.sender.tagline,
            roleId = req.roleId,
            roleName = roleName,
            status = req.status.name,
            createdAt = formatTimeAgo(req.createdAt)
        )
    }

    private fun toResponse(
        collab: CollabEntity,
        userId: String,
        acceptedRequests: List<CollabConnectRequest>,
        upvoteCount: Long = 0,
        hasUpvoted: Boolean = false
    ): CollabResponse {
        val memberImages = mutableListOf<String>()
        collab.author.image?.let { memberImages.add(it) }
        acceptedRequests.forEach { req ->
            req.sender.image?.let { memberImages.add(it) }
        }

        val joinedMemberCount = 1 + acceptedRequests.count { it.sender.uid != collab.author.uid }

        return CollabResponse(
            id = collab.id?.toString() ?: "",
            title = collab.title,
            description = collab.description,
            collabType = collab.collabType,
            authorName = collab.author.name.ifBlank { "Unknown User" },
            authorId = collab.author.uid,
            isCurrentUser = collab.author.uid == userId,
            authorImage = collab.author.image,
            requirements = emptyList(),
            roles = collab.roles,
            skills = collab.skills,
            timeAgo = formatTimeAgo(collab.createdAt),
            participantsNeeded = collab.participantsNeeded,
            deadline = collab.deadline,
            projectUrl = collab.projectUrl,
            logoUrl = collab.logoUrl,
            coverImageUrl = collab.coverImageUrl,
            status = collab.status,
            memberImages = memberImages,
            joinedMemberCount = joinedMemberCount,
            upvoteCount = upvoteCount.toInt(),
            hasUpvoted = hasUpvoted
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

    // Upvote functionality
    data class UpvoteResult(val upvoteCount: Int, val hasUpvoted: Boolean)

    @Transactional
    fun upvoteProject(collabId: UUID, userId: String): UpvoteResult {
        val collab = collabRepository.findById(collabId).orElseThrow { 
            CollabNotFoundException("Project not found") 
        }
        val user = userRepository.findById(userId).orElseThrow { 
            ResponseStatusException(HttpStatus.NOT_FOUND, "User not found") 
        }

        // Check if already upvoted
        val existing = projectUpvoteRepository.findByProjectIdAndUserUid(collabId, userId)
        if (existing != null) {
            // Already upvoted, return current state
            val count = projectUpvoteRepository.countByProjectId(collabId)
            return UpvoteResult(count.toInt(), true)
        }

        // Create new upvote
        val upvote = ProjectUpvote(
            project = collab,
            user = user,
            createdAt = LocalDateTime.now()
        )
        projectUpvoteRepository.save(upvote)

        val count = projectUpvoteRepository.countByProjectId(collabId)
        return UpvoteResult(count.toInt(), true)
    }

    @Transactional
    fun removeUpvote(collabId: UUID, userId: String): UpvoteResult {
        collabRepository.findById(collabId).orElseThrow { 
            CollabNotFoundException("Project not found") 
        }

        // Remove upvote if exists
        projectUpvoteRepository.deleteByProjectIdAndUserUid(collabId, userId)

        val count = projectUpvoteRepository.countByProjectId(collabId)
        return UpvoteResult(count.toInt(), false)
    }

    private fun getUpvoteInfo(collabIds: List<UUID>, userId: String): Map<UUID, Pair<Long, Boolean>> {
        if (collabIds.isEmpty()) return emptyMap()

        val upvoteCounts = projectUpvoteRepository.countUpvotesByProjectIds(collabIds)
            .associate { it.getProjectId() to it.getUpvoteCount() }
        
        val upvotedIds = projectUpvoteRepository.findUpvotedProjectIds(collabIds, userId).toSet()

        return collabIds.associateWith { projectId ->
            Pair(upvoteCounts[projectId] ?: 0L, upvotedIds.contains(projectId))
        }
    }
}
