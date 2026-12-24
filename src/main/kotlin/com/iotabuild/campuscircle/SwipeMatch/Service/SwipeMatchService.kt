package com.iotabuild.campuscircle.SwipeMatch.Service

import com.iotabuild.campuscircle.ChatFeature.Models.ChatMessageEntity
import com.iotabuild.campuscircle.ChatFeature.Models.ChatParticipantEntity
import com.iotabuild.campuscircle.ChatFeature.Models.ChatRoomEntity
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatMessageRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatParticipantRepository
import com.iotabuild.campuscircle.ChatFeature.Repository.ChatRoomRepository
import com.iotabuild.campuscircle.Notification.event.ConnectionRequestEvent
import com.iotabuild.campuscircle.Notification.service.NotificationCommandService
import com.iotabuild.campuscircle.notifications.email.application.service.SendSwipeMatchNoteEmailUseCase
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeActionRequest
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeActionResponse
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeCardDto
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeMatchFeedResponse
import com.iotabuild.campuscircle.UserService.Models.DTOs.UserProfileResponse
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.UserService.Service.UserService
import com.iotabuild.campuscircle.realtime.model.ChatMessageCreatedPayload
import com.iotabuild.campuscircle.realtime.model.ChatUpdatedPayload
import com.iotabuild.campuscircle.realtime.model.SocketEvent
import com.iotabuild.campuscircle.realtime.model.SocketEventType
import com.iotabuild.campuscircle.realtime.sender.SocketSender
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlin.math.abs

/**
 * Service handling swipe matching functionality for user profiles
 * Provides profile card feed generation and swipe action processing
 */
@Service
class SwipeMatchService(
    private val userRepository: UserRepository,
    private val userService: UserService,
    private val chatRoomRepository: ChatRoomRepository,
    private val chatParticipantRepository: ChatParticipantRepository,
    private val chatMessageRepository: ChatMessageRepository,
    private val socketSender: SocketSender,
    private val notificationCommandService: NotificationCommandService,
    private val sendSwipeMatchNoteEmailUseCase: SendSwipeMatchNoteEmailUseCase? = null
) {
    
    private val logger = LoggerFactory.getLogger(SwipeMatchService::class.java)
    
    companion object {
        private const val MIN_PROFILE_COMPLETION_SCORE = 60
        private const val DEFAULT_PAGE_SIZE = 50
    }

    /**
     * Fetches a feed of swipeable profile cards for the current user
     * Only includes profiles with completion score > 60%
     */
    fun getSwipeFeed(
        currentUserId: String, 
        page: Int = 0, 
        size: Int = DEFAULT_PAGE_SIZE
    ): SwipeMatchFeedResponse {
        try {
            logger.debug("Fetching swipe feed for user: $currentUserId, page: $page, size: $size")
            
            val allUsers = userRepository.findAll()
            val totalUsers = allUsers.count { it.uid != currentUserId }
            
            val profileCards = allUsers
                .asSequence()
                .filter { it.uid != currentUserId }
                .mapNotNull { user -> buildProfileCard(user.uid, currentUserId) }
                .sortedByDescending { it.matchPercentage }
                .toList()
            
            val hasMore = (page + 1) * size < totalUsers
            
            logger.info("Retrieved ${profileCards.size} profile cards for user: $currentUserId")
            
            return SwipeMatchFeedResponse(
                cards = profileCards,
                totalProfiles = profileCards.size,
                hasMore = true
            )
        } catch (e: Exception) {
            logger.error("Error fetching swipe feed for user $currentUserId", e)
            return SwipeMatchFeedResponse()
        }
    }

    /**
     * Processes a swipe action matching mobile app flow:
     * - CONNECT (or empty action): Create room with PENDING status
     * - ACCEPT: Update room to ACCEPTED and broadcast WebSocket event
     * - PASS/REJECT: Skip or reject the profile
     */
    @Transactional
    fun performSwipeAction(currentUserId: String, request: SwipeActionRequest): SwipeActionResponse {
        return try {
            // Default to CONNECT if action is empty/blank (mobile sends swipe right without action)
            val action = if (request.action.isBlank()) "CONNECT" else request.action.uppercase()
            
            logger.debug("Processing swipe action: $action from $currentUserId to ${request.targetUserId}")
            
            when (action) {
                "CONNECT" -> handleConnectAction(currentUserId, request.targetUserId, request.note)
                "ACCEPT" -> handleAcceptAction(currentUserId, request)
                "PASS", "REJECT" -> {
                    // For PASS/REJECT, return a dummy response as mobile doesn't process it
                    SwipeActionResponse(status = "PASSED", roomId = "")
                }
                else -> throw IllegalArgumentException("Invalid action: ${request.action}")
            }
        } catch (e: Exception) {
            logger.error("Error performing swipe action for user $currentUserId", e)
            throw e
        }
    }

    /**
     * Handles CONNECT action: Creates or finds room with PENDING status
     * Sends push notification and WebSocket event to recipient
     * If note is provided, creates an initial message
     */
    private fun handleConnectAction(currentUserId: String, targetUserId: String, note: String?): SwipeActionResponse {
        // Check if room already exists
        val existingRoom = chatRoomRepository.findRoomBetweenUsers(currentUserId, targetUserId)
        
        if (existingRoom != null) {
            // Room exists - check status
            if (existingRoom.status == "ACCEPTED") {
                logger.info("Room already ACCEPTED between $currentUserId and $targetUserId")
                return SwipeActionResponse(
                    status = "ACCEPTED",
                    roomId = existingRoom.id.toString()
                )
            } else if (existingRoom.status == "PENDING") {
                logger.info("Room already PENDING between $currentUserId and $targetUserId")
                return SwipeActionResponse(
                    status = "PENDING",
                    roomId = existingRoom.id.toString()
                )
            } else {
                // Status is REJECTED - reset to PENDING
                existingRoom.status = "PENDING"
                existingRoom.initiatedByUid = currentUserId
                existingRoom.updatedAt = LocalDateTime.now()
                chatRoomRepository.save(existingRoom)
                
                logger.info("Reset room from REJECTED to PENDING: ${existingRoom.id}")
                return SwipeActionResponse(
                    status = "PENDING",
                    roomId = existingRoom.id.toString()
                )
            }
        }
        
        // Create new room with PENDING status
        val newRoom = ChatRoomEntity(
            status = "PENDING",
            initiatedByUid = currentUserId,
            updatedAt = LocalDateTime.now()
        )
        val savedRoom = chatRoomRepository.save(newRoom)
        
        // Add participants
        val sender = userRepository.findById(currentUserId)
            .orElseThrow { IllegalArgumentException("Sender not found: $currentUserId") }
        val recipient = userRepository.findById(targetUserId)
            .orElseThrow { IllegalArgumentException("Recipient not found: $targetUserId") }
        
        chatParticipantRepository.save(ChatParticipantEntity(room = savedRoom, user = sender))
        chatParticipantRepository.save(ChatParticipantEntity(room = savedRoom, user = recipient))
        
        logger.info("Created PENDING room ${savedRoom.id} between $currentUserId and $targetUserId")
        
        // Create initial message with note if provided
        var initialMessage: ChatMessageEntity? = null
        if (!note.isNullOrBlank()) {
            try {
                initialMessage = ChatMessageEntity(
                    id = UUID.randomUUID(),
                    room = savedRoom,
                    sender = sender,
                    text = note,
                    attachmentUrl = null,
                    createdAt = LocalDateTime.now(),
                    isRead = false
                )
                chatMessageRepository.save(initialMessage)
                logger.info("Created initial message in room ${savedRoom.id} with note")
            } catch (e: Exception) {
                logger.error("Failed to create initial message in room ${savedRoom.id}", e)
                // Don't fail the room creation if message creation fails
            }
        }
        
        // Send push notification to recipient
        try {
            val connectionRequestEvent = ConnectionRequestEvent(
                receiverUid = targetUserId,
                senderUid = currentUserId,
                requestId = savedRoom.id,
                note = null  // Don't save note with notification
            )
            notificationCommandService.handle(connectionRequestEvent)
            logger.info("Sent push notification for swipe request to $targetUserId")
        } catch (e: Exception) {
            logger.error("Failed to send push notification for swipe request", e)
            // Don't fail room creation if notification fails
        }

        // Independent swipe-match note email (never blocks match creation or push)
        if (initialMessage != null) {
            try {
                sendSwipeMatchNoteEmailUseCase?.enqueueForSwipeMatchNote(
                    roomId = savedRoom.id,
                    senderUserId = currentUserId,
                    recipientUserId = targetUserId,
                    noteText = note
                )
            } catch (e: Exception) {
                logger.error("Failed to enqueue swipe-match note email for room ${savedRoom.id}", e)
            }
        }
        
        // Send WebSocket event to recipient about new message
        if (initialMessage != null) {
            try {
                val timestamp = initialMessage.createdAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                val socketEvent = SocketEvent(
                    eventType = SocketEventType.CHAT_MESSAGE,
                    payload = ChatMessageCreatedPayload(
                        messageId = initialMessage.id.toString(),
                        roomId = savedRoom.id.toString(),
                        senderUid = currentUserId,
                        text = initialMessage.text,
                        attachmentUrl = null,
                        timestamp = timestamp,
                        read = false
                    )
                )
                socketSender.sendToUser(targetUserId, socketEvent)
                logger.info("Sent WebSocket CHAT_MESSAGE event to $targetUserId for initial message")
            } catch (e: Exception) {
                logger.error("Failed to send WebSocket event for initial message", e)
                // Don't fail room creation if WebSocket fails
            }
        }
        
        return SwipeActionResponse(
            status = "PENDING",
            roomId = savedRoom.id.toString()
        )
    }

    /**
     * Handles ACCEPT action: Updates room to ACCEPTED and broadcasts WebSocket event
     */
    private fun handleAcceptAction(currentUserId: String, request: SwipeActionRequest): SwipeActionResponse {
        val roomId = request.roomId 
            ?: throw IllegalArgumentException("roomId is required for ACCEPT action")
        
        val roomUuid = try {
            java.util.UUID.fromString(roomId)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid roomId format: $roomId")
        }
        
        val room = chatRoomRepository.findById(roomUuid)
            .orElseThrow { IllegalArgumentException("Room not found: $roomId") }
        
        // Idempotency check: if already ACCEPTED, return success immediately
        if (room.status == "ACCEPTED") {
            logger.info("Room $roomId already ACCEPTED, returning idempotent response")
            return SwipeActionResponse(
                status = "ACCEPTED",
                roomId = roomId
            )
        }
        
        // Update room status to ACCEPTED
        room.status = "ACCEPTED"
        room.updatedAt = LocalDateTime.now()
        chatRoomRepository.save(room)
        
        logger.info("Room $roomId status updated to ACCEPTED by user $currentUserId")
        
        // Broadcast CHAT_UPDATED WebSocket event to both participants
        val participants = chatParticipantRepository.findByRoomId(roomUuid)
        val socketEvent = SocketEvent(
            eventType = SocketEventType.CHAT_UPDATED,
            payload = ChatUpdatedPayload(
                roomId = roomId,
                status = "ACCEPTED"
            )
        )
        
        participants.forEach { participant ->
            socketSender.sendToUser(participant.user.uid, socketEvent)
            logger.debug("Sent CHAT_UPDATED event to user: ${participant.user.uid}")
        }
        
        return SwipeActionResponse(
            status = "ACCEPTED",
            roomId = roomId
        )
    }

    /**
     * Builds a profile card with match percentage for a given user
     * Returns null if profile doesn't meet minimum completion requirements
     */
    private fun buildProfileCard(userId: String, currentUserId: String): SwipeCardDto? {
        return try {
            userService.getUserById(userId, currentUserId)?.let { profile ->
                val completionScore = calculateProfileCompletionScore(profile)
                
                if (completionScore >= MIN_PROFILE_COMPLETION_SCORE) {
                    val skillNames = profile.skills.map { it.name }
                    val matchScore = calculateMatchPercentage(currentUserId, userId, skillNames)
                    
                    SwipeCardDto(
                        id = userId,
                        matchPercentage = matchScore,
                        profile = profile
                    )
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            logger.warn("Error building profile card for user $userId", e)
            null
        }
    }

    /**
     * Calculates profile completion score based on various profile fields
     * Score ranges from 0 to 100
     */
    private fun calculateProfileCompletionScore(profile: UserProfileResponse): Int {
        var score = 0
        
        if (!profile.baseProfile.image.isNullOrBlank()) score += 15
        if (profile.baseProfile.tagline.isNotBlank()) score += 15
        if (profile.baseProfile.summary.isNotBlank()) score += 15
        if (profile.education != null && 
            (profile.education.college.isNotBlank() || profile.education.course.isNotBlank())) {
            score += 20
        }
        if (profile.skills.isNotEmpty()) score += 20
        if (profile.matchPreferences.isNotEmpty()) score += 15
        
        return score.coerceIn(0, 100)
    }

    /**
     * Calculates match percentage between current user and target profile
     * Returns percentage between 75-99
     */
    private fun calculateMatchPercentage(userId: String, targetId: String, skills: List<String>): Int {
        val baseSeed = abs((userId + targetId).hashCode())
        val baseScore = 75 + (baseSeed % 21)
        val skillBonus = if (skills.isNotEmpty()) minOf(skills.size * 2, 4) else 0
        return minOf(baseScore + skillBonus, 99)
    }
}
