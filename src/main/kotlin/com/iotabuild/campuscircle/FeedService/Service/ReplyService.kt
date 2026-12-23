package com.iotabuild.campuscircle.FeedService.Service

import com.iotabuild.campuscircle.Common.exception.ReplyNotFoundException
import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.FeedService.Models.DTOs.CreateReplyRequest
import com.iotabuild.campuscircle.FeedService.Models.DTOs.ReplyResponse
import com.iotabuild.campuscircle.FeedService.Models.Entity.ReplyEntity
import com.iotabuild.campuscircle.FeedService.Repository.ReplyLikeRepository
import com.iotabuild.campuscircle.FeedService.Repository.ReplyRepository
import com.iotabuild.campuscircle.FeedService.Repository.PostsRepository
import com.iotabuild.campuscircle.FeedService.Models.mapper.ReplyMapper
import com.iotabuild.campuscircle.FeedService.exceptions.PostNotFoundException
import com.iotabuild.campuscircle.Notification.event.PostCommentedEvent
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import jakarta.ws.rs.BadRequestException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.web.server.ResponseStatusException
import java.util.UUID

@Service
class ReplyService(
    private val replyRepository: ReplyRepository,
    private val userRepository: UserRepository,
    private val postsRepository: PostsRepository,
    private val likeRepository: ReplyLikeRepository,
    private val mapper: ReplyMapper,
    private val publisher: ApplicationEventPublisher
) {

    fun createReply(postId: UUID, currentUserId: String, request: CreateReplyRequest): ReplyResponse {
        val post = postsRepository.findByIdAndDeletedFalse(postId)
            ?: throw PostNotFoundException(postId.toString())

        val author = userRepository.findById(currentUserId)
            .orElseThrow { UserNotFoundException(currentUserId) }

        // Validate parent reply if provided
        val parentReply = request.parentReplyId?.let { parentId ->
            val parent = replyRepository.findByIdAndDeletedFalse(parentId)
                ?: throw ReplyNotFoundException(parentId)
            if (parent.post?.id != post.id) {
                throw BadRequestException("Parent reply does not belong to this post")
            }
            parent
        }

        // Validate content/image
        if (request.content.isBlank() && request.imageUrl.isNullOrBlank()) {
            throw BadRequestException("Reply must contain text or image")
        }

        // Resolve mentioned user
        val mentionedUser = request.mentionedUserId?.let { uid ->
            userRepository.findById(uid)
                .orElseThrow { UserNotFoundException(uid) }
        }

        val replyEntity = ReplyEntity(
            post = post,
            author = author,
            parent = parentReply,
            content = request.content.trim(),
            imageUrl = request.imageUrl,
            mentionedUser = mentionedUser
        )
        val saved = replyRepository.save(replyEntity)

        // Increment post reply count
        post.replyCount = post.replyCount + 1
        postsRepository.save(post)

        // Publish comment notification (skip if commenting on own post)
        if (post.author.uid != currentUserId) {
            val receiverUid = post.author.uid
            publisher.publishEvent(PostCommentedEvent(receiverUid, currentUserId, postId))
        }

        return mapper.toResponse(saved, currentUserId, false, 0L, 0L)
    }

    fun getAllReplies(postId: UUID, currentUserId: String): List<ReplyResponse> {
        postsRepository.findByIdAndDeletedFalse(postId)
            ?: throw PostNotFoundException(postId.toString())

        val replies = replyRepository.findAllByPostIdAndParentIsNullAndDeletedFalseOrderByCreatedAtAsc(postId)
        if (replies.isEmpty()) return emptyList()

        val replyIds = replies.mapNotNull { it.id }
        val likedSet = likeRepository.findAllByUserUidAndReplyIdIn(currentUserId, replyIds)
            .mapNotNull { it.reply.id }
            .toSet()

        val likeCountMap = likeRepository.countLikesByReplyIds(replyIds)
            .associate { it.getReplyId() to it.getCount() }

        val childCountMap = replyRepository.countChildrenByParentIds(replyIds)
            .associate { it.getParentId() to it.getCount() }

        return replies.map { reply ->
            val id = requireNotNull(reply.id)
            mapper.toResponse(
                reply,
                currentUserId,
                likedSet.contains(id),
                likeCountMap[id] ?: 0L,
                childCountMap[id] ?: 0L
            )
        }
    }

    fun getChildReplies(parentReplyId: UUID, currentUserId: String): List<ReplyResponse> {
        replyRepository.findByIdAndDeletedFalse(parentReplyId)
            ?: throw ReplyNotFoundException(parentReplyId)

        val replies = replyRepository.findByParentIdAndDeletedFalseOrderByCreatedAtAsc(parentReplyId)
        if (replies.isEmpty()) return emptyList()

        val replyIds = replies.mapNotNull { it.id }
        val likedSet = likeRepository.findAllByUserUidAndReplyIdIn(currentUserId, replyIds)
            .mapNotNull { it.reply.id }
            .toSet()

        val likeCountMap = likeRepository.countLikesByReplyIds(replyIds)
            .associate { it.getReplyId() to it.getCount() }

        val childCountMap = replyRepository.countChildrenByParentIds(replyIds)
            .associate { it.getParentId() to it.getCount() }

        return replies.map { reply ->
            val id = requireNotNull(reply.id)
            mapper.toResponse(
                reply,
                currentUserId,
                likedSet.contains(id),
                likeCountMap[id] ?: 0L,
                childCountMap[id] ?: 0L
            )
        }
    }

    fun deleteReply(replyId: UUID, currentUserId: String) {
        val reply = replyRepository.findByIdAndDeletedFalse(replyId)
            ?: throw ResponseStatusException(HttpStatus.NOT_FOUND, "Reply not found")

        if (reply.author.uid != currentUserId) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot delete this reply")
        }

        reply.deleted = true
        reply.deletedAt = java.time.Instant.now()
        reply.updatedAt = java.time.Instant.now()
        replyRepository.save(reply)
    }

    fun editReply(replyId: UUID, currentUserId: String, request: String) {
        val reply = replyRepository.findByIdAndDeletedFalse(replyId)
            ?: throw ReplyNotFoundException(replyId)

        if (reply.author.uid != currentUserId) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot edit this reply")
        }

        val trimmed = request.trim()
        if (trimmed.isBlank()) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Reply content cannot be empty")
        }
        if (trimmed.length > 2000) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Reply content cannot exceed 2000 characters")
        }

        reply.content = trimmed
        reply.updatedAt = java.time.Instant.now()
    }
}
