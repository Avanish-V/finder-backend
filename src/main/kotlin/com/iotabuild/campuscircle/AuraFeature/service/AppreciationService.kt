package com.iotabuild.campuscircle.AuraFeature.service

import com.iotabuild.campuscircle.AuraFeature.Entity.Appreciation
import com.iotabuild.campuscircle.AuraFeature.Entity.AppreciationTargetType
import com.iotabuild.campuscircle.AuraFeature.Entity.AuraTransactionEntity
import com.iotabuild.campuscircle.AuraFeature.dto.AuraTransactionType
import com.iotabuild.campuscircle.AuraFeature.dto.AppreciationRequest
import com.iotabuild.campuscircle.AuraFeature.dto.AppreciationResponse
import com.iotabuild.campuscircle.AuraFeature.event.AppreciationReceivedEvent
import com.iotabuild.campuscircle.AuraFeature.repository.AppreciationRepository
import com.iotabuild.campuscircle.AuraFeature.repository.AuraRuleRepository
import com.iotabuild.campuscircle.AuraFeature.repository.AuraTransactionRepository
import com.iotabuild.campuscircle.AuraFeature.repository.UserAuraRepository
import com.iotabuild.campuscircle.FeedService.Repository.PostsRepository
import com.iotabuild.campuscircle.FeedService.Repository.ReplyRepository
import com.iotabuild.campuscircle.Notification.service.NotificationCommandService
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import jakarta.transaction.Transactional
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.util.UUID

/**
 * Manages appreciation giving for posts and comments.
 * Enforces credit limits, duplicate prevention, and authorization.
 */
@Service
open class AppreciationService(
    private val appreciationRepository: AppreciationRepository,
    private val userRepository: UserRepository,
    private val userAuraRepository: UserAuraRepository,
    private val auraRuleRepository: AuraRuleRepository,
    private val auraTransactionRepository: AuraTransactionRepository,
    private val postRepository: PostsRepository,
    private val replyRepository: ReplyRepository,
    private val notificationService: NotificationCommandService
) {
    private val logger = LoggerFactory.getLogger(AppreciationService::class.java)

    /**
     * Give appreciation to a post or comment.
     * Validates credits, prevents duplicates, awards points to receiver.
     */
    @Transactional
    open fun appreciate(senderId: String, request: AppreciationRequest): AppreciationResponse {
        // Validate sender exists and has credits
        val sender = userRepository.findById(senderId).orElseThrow {
            IllegalArgumentException("Sender not found: $senderId")
        }

        val senderAura = userAuraRepository.findById(senderId).orElse(null)
            ?: throw IllegalStateException("Sender aura metadata not found")

        // Refresh credits if needed
        val today = LocalDate.now()
        if (senderAura.creditsResetDate == null || senderAura.creditsResetDate!!.isBefore(today)) {
            senderAura.dailyAppreciationCredits = 3
            senderAura.creditsResetDate = today
        }

        // Check available credits
        if (senderAura.dailyAppreciationCredits <= 0) {
            throw InsufficientCreditsException("No appreciation credits remaining today")
        }

        // Check for duplicate appreciation
        if (appreciationRepository.existsBySenderIdAndTargetTypeAndTargetId(
                senderId, request.targetType, request.targetId
            )) {
            throw DuplicateAppreciationException("You have already appreciated this ${request.targetType.name.lowercase()}")
        }

        // Determine receiver and validate target based on type
        val receiverId = when (request.targetType) {
            AppreciationTargetType.POST -> validateAndGetPostReceiver(senderId, request.targetId)
            AppreciationTargetType.COMMENT -> validateAndGetCommentReceiver(senderId, request.targetId)
        }

        // Prevent self-appreciation
        if (senderId == receiverId) {
            throw SelfAppreciationException("Cannot appreciate your own ${request.targetType.name.lowercase()}")
        }

        // Get reward amount from rules
        val ruleCode = when (request.targetType) {
            AppreciationTargetType.POST -> "POST_APPRECIATION_RECEIVED"
            AppreciationTargetType.COMMENT -> "COMMENT_APPRECIATION_RECEIVED"
        }

        val rule = auraRuleRepository.findByCode(ruleCode)
            ?: throw IllegalStateException("$ruleCode rule not found")

        if (!rule.enabled) {
            throw IllegalStateException("Appreciation for ${request.targetType.name.lowercase()} is currently disabled")
        }

        val pointsAwarded = rule.points

        // Create appreciation record
        val appreciation = Appreciation(
            senderId = senderId,
            receiverId = receiverId,
            targetType = request.targetType,
            targetId = request.targetId,
            message = request.message?.take(500),
            pointsAwarded = pointsAwarded
        )
        val savedAppreciation = appreciationRepository.save(appreciation)

        // Award points to receiver
        val receiver = userRepository.findById(receiverId).orElseThrow {
            IllegalArgumentException("Receiver not found: $receiverId")
        }
        receiver.auraPoints += pointsAwarded

        // Create transaction for receiver
        val transactionType = when (request.targetType) {
            AppreciationTargetType.POST -> AuraTransactionType.POST_APPRECIATION_RECEIVED
            AppreciationTargetType.COMMENT -> AuraTransactionType.COMMENT_APPRECIATION_RECEIVED
        }

        auraTransactionRepository.save(
            AuraTransactionEntity(
                userId = receiverId,
                amount = pointsAwarded,
                type = transactionType,
                sourceType = "APPRECIATION",
                sourceId = savedAppreciation.id.toString(),
                description = "Received appreciation on ${request.targetType.name.lowercase()}",
                idempotencyKey = "appreciation:${savedAppreciation.id}"
            )
        )

        // Consume sender's credit
        senderAura.dailyAppreciationCredits -= 1

        // Save updates
        userRepository.save(receiver)
        userAuraRepository.save(senderAura)

        logger.info("User $senderId appreciated ${request.targetType.name.lowercase()} $request.targetId by $receiverId: +$pointsAwarded points")

        // Trigger notification to receiver
        try {
            val targetUuid = UUID.fromString(request.targetId)
            val postUuid = when (request.targetType) {
                AppreciationTargetType.POST -> targetUuid
                AppreciationTargetType.COMMENT -> {
                    val comment = replyRepository.findById(targetUuid).orElse(null)
                    comment?.post?.id ?: targetUuid
                }
            }
            
            notificationService.handle(
                AppreciationReceivedEvent(
                    receiverUid = receiverId,
                    senderUid = senderId,
                    postId = postUuid,
                    targetType = request.targetType,
                    targetId = targetUuid,
                    pointsAwarded = pointsAwarded,
                    message = request.message
                )
            )
        } catch (e: Exception) {
            logger.error("Failed to send appreciation notification: ${e.message}", e)
            // Don't fail the entire operation if notification fails
        }

        return AppreciationResponse(
            appreciationId = savedAppreciation.id.toString(),
            senderId = senderId,
            receiverId = receiverId,
            targetType = request.targetType,
            targetId = request.targetId,
            pointsAwarded = pointsAwarded,
            remainingCredits = senderAura.dailyAppreciationCredits,
            message = request.message
        )
    }

    /**
     * Validate post exists, is visible, and return author ID.
     */
    private fun validateAndGetPostReceiver(senderId: String, postId: String): String {
        val postUuid = try {
            UUID.fromString(postId)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid post ID format")
        }

        val post = postRepository.findById(postUuid).orElseThrow {
            NotFoundException("Post not found")
        }

        // Check if deleted
        if (post.deleted) {
            throw IllegalStateException("Post is not eligible for appreciation")
        }

        return post.author.uid
    }

    /**
     * Validate comment exists, sender owns parent post, and return commenter ID.
     */
    private fun validateAndGetCommentReceiver(senderId: String, commentId: String): String {
        val commentUuid = try {
            UUID.fromString(commentId)
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid comment ID format")
        }

        val comment = replyRepository.findById(commentUuid).orElseThrow {
            NotFoundException("Comment not found")
        }

        // Check if comment is deleted
        if (comment.deleted) {
            throw IllegalStateException("Comment is not eligible for appreciation")
        }

        val post = comment.post

        // Validate sender owns the parent post
        if (post.author.uid != senderId) {
            throw UnauthorizedAppreciationException("Only the post owner can appreciate comments")
        }

        return comment.author.uid
    }

    /**
     * Get remaining appreciation credits for a user.
     */
    fun getAppreciationCredits(userId: String): Int {
        val userAura = userAuraRepository.findById(userId).orElse(null)
            ?: return 3 // Default if no metadata exists yet

        val today = LocalDate.now()
        if (userAura.creditsResetDate == null || userAura.creditsResetDate!!.isBefore(today)) {
            return 3 // Will be refreshed on next appreciation
        }

        return userAura.dailyAppreciationCredits
    }
}

// Custom exceptions
class InsufficientCreditsException(message: String) : RuntimeException(message)
class DuplicateAppreciationException(message: String) : RuntimeException(message)
class SelfAppreciationException(message: String) : RuntimeException(message)
class UnauthorizedAppreciationException(message: String) : RuntimeException(message)
class NotFoundException(message: String) : RuntimeException(message)
