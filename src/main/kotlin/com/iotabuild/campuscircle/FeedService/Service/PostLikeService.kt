package com.iotabuild.campuscircle.FeedService.Service

import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.FeedService.Models.DTOs.UpvotedUserResponse
import com.iotabuild.campuscircle.FeedService.Models.Entity.PostLikeEntity
import com.iotabuild.campuscircle.FeedService.Models.Entity.PostsEntity
import com.iotabuild.campuscircle.FeedService.Repository.PostLikeRepository
import com.iotabuild.campuscircle.FeedService.Repository.PostsRepository
import com.iotabuild.campuscircle.FeedService.exceptions.PostNotFoundException
import com.iotabuild.campuscircle.Notification.event.PostLikedEvent
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import jakarta.transaction.Transactional
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.stereotype.Service
import java.util.UUID
import kotlin.math.max

@Service
open class PostLikeService(
    private val postLikeRepository: PostLikeRepository,
    private val userRepository: UserRepository,
    private val postsRepository: PostsRepository,
    private val publisher: ApplicationEventPublisher
) {
    @Transactional
    open fun likePost(postId: UUID, currentUserId: String) {
        val post = postsRepository.findById(postId).orElseThrow {
            PostNotFoundException(postId.toString())
        }
        val alreadyLiked = postLikeRepository.existsByPostIdAndUserUid(postId, currentUserId)
        val user = userRepository.findById(currentUserId).orElseThrow {
            UserNotFoundException("User not found with id: $currentUserId")
        }

        if (!alreadyLiked) {
            postLikeRepository.save(PostLikeEntity(post = post, user = user))
            post.likeCount = post.likeCount + 1
            postsRepository.save(post)
        }

        publishLikeEventIfNeeded(!alreadyLiked, user, post)
    }

    @Transactional
    open fun unlikePost(postId: UUID, currentUserId: String) {
        val post = postsRepository.findById(postId).orElseThrow {
            PostNotFoundException(postId.toString())
        }
        val deleted = postLikeRepository.deleteByPostIdAndUserUid(postId, currentUserId)
        if (deleted > 0) {
            post.likeCount = max(0L, post.likeCount - deleted)
            postsRepository.save(post)
        }
    }

    private fun publishLikeEventIfNeeded(isNewLike: Boolean, user: UserEntity, post: PostsEntity) {
        if (isNewLike && user.uid != post.author.uid) {
            post.id?.let {
                // receiverUid = post.author.uid (who gets the notification)
                // senderUid = user.uid (who liked the post)
                publisher.publishEvent(PostLikedEvent(post.author.uid, user.uid, it))
            }
        }
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    open fun getPostUpvoters(postId: UUID, page: Int = 0, size: Int = 20): Page<UpvotedUserResponse> {
        if (!postsRepository.existsById(postId)) {
            throw PostNotFoundException(postId.toString())
        }
        val pageable = PageRequest.of(page, size)
        return postLikeRepository.findUpvotersByPostId(postId, pageable)
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    open fun getAllPostUpvoters(postId: UUID): List<UpvotedUserResponse> {
        return postLikeRepository.findAllUpvotersByPostId(postId)
    }
}
