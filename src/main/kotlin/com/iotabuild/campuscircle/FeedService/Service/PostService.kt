package com.iotabuild.campuscircle.FeedService.Service

import com.fasterxml.jackson.annotation.JsonSubTypes
import com.fasterxml.jackson.annotation.JsonTypeInfo

import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.FeedService.Models.DTOs.AuthorDetails
import com.iotabuild.campuscircle.FeedService.Models.Entity.FeedMediaEntity
import com.iotabuild.campuscircle.FeedService.Models.Entity.MediaType
import com.iotabuild.campuscircle.FeedService.Models.Entity.PostType
import com.iotabuild.campuscircle.FeedService.Models.Entity.PostsEntity
import com.iotabuild.campuscircle.FeedService.Models.mapper.PostMapper
import com.iotabuild.campuscircle.FeedService.Repository.MediaPostRepository
import com.iotabuild.campuscircle.FeedService.Repository.PostLikeRepository
import com.iotabuild.campuscircle.FeedService.Repository.PostsRepository
import com.iotabuild.campuscircle.FeedService.exceptions.PostNotFoundException
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.server.ResponseStatusException
import java.time.Instant
import java.util.UUID

enum class AttachmentType {
    IMAGE,
    VIDEO,
    DOCUMENT,
    POLL,
    TEAM_FORMATION
}

@JsonTypeInfo(
    use = JsonTypeInfo.Id.NAME,
    include = JsonTypeInfo.As.PROPERTY,
    property = "type",
    visible = true
)
@JsonSubTypes(
    JsonSubTypes.Type(value = ImageAttachmentDto::class, name = "IMAGE"),
    JsonSubTypes.Type(value = VideoAttachmentDto::class, name = "VIDEO"),
    JsonSubTypes.Type(value = DocumentAttachmentDto::class, name = "DOCUMENT"),
    JsonSubTypes.Type(value = PollAttachmentDto::class, name = "POLL"),
    JsonSubTypes.Type(value = TeamFormationAttachmentDto::class, name = "TEAM_FORMATION")
)
interface AttachmentDto

data class ImageAttachmentDto(
    val type: AttachmentType = AttachmentType.IMAGE,
    val images: List<String> = emptyList(),
    val widths: List<Int>? = null,
    val heights: List<Int>? = null,
    val aspectRatios: List<Float>? = null
) : AttachmentDto

data class VideoAttachmentDto(
    val type: AttachmentType = AttachmentType.VIDEO,
    val videoUrl: String = "",
    val thumbnailUrl: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val aspectRatio: Float? = null
) : AttachmentDto

data class DocumentAttachmentDto(
    val type: AttachmentType = AttachmentType.DOCUMENT,
    val url: String = "",
    val name: String = "",
    val thumbnailUrl: String? = null,
    val size: Long = 0L
) : AttachmentDto

data class PollAttachmentDto(
    val type: AttachmentType = AttachmentType.POLL,
    val options: List<String> = emptyList()
) : AttachmentDto

data class TeamFormationAttachmentDto(
    val type: AttachmentType = AttachmentType.TEAM_FORMATION,
    val teamType: String = "",
    val requiredSkills: List<String> = emptyList()
) : AttachmentDto

data class MediaPost(
    val mediaUrl: String = "",
    val mediaType: MediaType = MediaType.IMAGE,
    val position: Int = 0,
    val thumbnailUrl: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val aspectRatio: Float? = null,
    val fileName: String? = null,
    val fileSize: Long? = null
)

data class CreatePostRequest(
    val caption: String? = null,
    val attachment: AttachmentDto? = null
)

data class PostRes(
    val postId: String,
    val caption: String,
    val attachment: AttachmentDto?,
    val author: AuthorDetails,
    val createdAt: Instant,
    val updatedAt: Instant,
    val likesCount: Int,
    val commentCount: Int,
    val isLiked: Boolean
)

@Service
open class PostService(
    private val postsRepository: PostsRepository,
    private val mediaPostRepository: MediaPostRepository,
    private val postLikeRepository: PostLikeRepository,
    private val userRepository: UserRepository,
    private val mapper: PostMapper,
    private val publisher: ApplicationEventPublisher
) {
    @Transactional
    open fun createPost(currentUserId: String, request: CreatePostRequest): PostRes {
        val author = userRepository.findById(currentUserId).orElseThrow {
            UserNotFoundException("User not found with id: $currentUserId")
        }
        val postType = when (request.attachment) {
            is ImageAttachmentDto -> PostType.IMAGE
            is VideoAttachmentDto -> PostType.VIDEO
            is DocumentAttachmentDto -> PostType.DOCUMENT
            else -> PostType.TEXT
        }

        val post = PostsEntity(
            author = author,
            caption = request.caption?.trim().orEmpty(),
            postType = postType
        )
        val savedPost = postsRepository.save(post)

        val mediaEntities: List<FeedMediaEntity> = when (val att = request.attachment) {
            is ImageAttachmentDto -> att.images.mapIndexed { index, imageUrl ->
                FeedMediaEntity(
                    post = savedPost,
                    mediaUrl = imageUrl,
                    mediaType = MediaType.IMAGE,
                    position = index,
                    width = att.widths?.getOrNull(index),
                    height = att.heights?.getOrNull(index),
                    aspectRatio = att.aspectRatios?.getOrNull(index)
                )
            }
            is VideoAttachmentDto -> listOf(
                FeedMediaEntity(
                    post = savedPost,
                    mediaUrl = att.videoUrl,
                    thumbnailUrl = att.thumbnailUrl,
                    mediaType = MediaType.VIDEO,
                    position = 0,
                    width = att.width,
                    height = att.height,
                    aspectRatio = att.aspectRatio
                )
            )
            is DocumentAttachmentDto -> listOf(
                FeedMediaEntity(
                    post = savedPost,
                    mediaUrl = att.url,
                    thumbnailUrl = att.thumbnailUrl,
                    mediaType = MediaType.DOCUMENT,
                    position = 0,
                    fileName = att.name,
                    fileSize = att.size
                )
            )
            else -> emptyList()
        }

        if (mediaEntities.isNotEmpty()) {
            mediaPostRepository.saveAll(mediaEntities)
        }

        val authorDetails = mapToAuthorDetails(author, currentUserId)
        val media = mediaEntities.map {
            MediaPost(
                mediaUrl = it.mediaUrl,
                mediaType = it.mediaType,
                position = it.position,
                thumbnailUrl = it.thumbnailUrl,
                width = it.width,
                height = it.height,
                aspectRatio = it.aspectRatio,
                fileName = it.fileName,
                fileSize = it.fileSize
            )
        }

        return mapper.toResponse(savedPost, authorDetails, media, false)
    }

    @Transactional(readOnly = true)
    open fun getFeed(currentUserId: String, page: Int, size: Int): Page<PostRes> {
        val pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))
        val posts = postsRepository.findAllByDeletedFalse(pageable)
        val postIds = posts.content.mapNotNull { it.id }
        val mediaByPost = mediaPostRepository.findAllByPostIdIn(postIds).groupBy { it.post?.id }

        return posts.map { post ->
            val postId = post.id ?: throw IllegalArgumentException("Post ID cannot be null")
            val isLiked = postLikeRepository.existsByPostIdAndUserUid(postId, currentUserId)
            val postMedia = mediaByPost[postId]?.sortedBy { it.position }?.map {
                MediaPost(
                    mediaUrl = it.mediaUrl,
                    mediaType = it.mediaType,
                    position = it.position,
                    thumbnailUrl = it.thumbnailUrl,
                    width = it.width,
                    height = it.height,
                    aspectRatio = it.aspectRatio,
                    fileName = it.fileName,
                    fileSize = it.fileSize
                )
            } ?: emptyList()
            val authorDetails = mapToAuthorDetails(post.author, currentUserId)
            mapper.toResponse(post, authorDetails, postMedia, isLiked)
        }
    }

    @Transactional(readOnly = true)
    open fun getUserPosts(userId: String, currentUserId: String, page: Int, size: Int): Page<PostRes> {
        val pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))
        val posts = postsRepository.findByAuthorUidAndDeletedFalseOrderByCreatedAtDesc(userId, pageable)
        val postIds = posts.content.mapNotNull { it.id }
        val mediaByPost = mediaPostRepository.findAllByPostIdIn(postIds).groupBy { it.post?.id }
        val likedPostEntities = postLikeRepository.findAllByUserUidAndPostIdIn(currentUserId, postIds)
        val likedPostIdSet = likedPostEntities.mapNotNull { it.post?.id }.toSet()

        return posts.map { post ->
            val postId = post.id ?: throw IllegalArgumentException("Post ID cannot be null")
            val isLiked = likedPostIdSet.contains(postId)
            val postMedia = mediaByPost[postId]?.sortedBy { it.position }?.map {
                MediaPost(
                    mediaUrl = it.mediaUrl,
                    mediaType = it.mediaType,
                    position = it.position,
                    thumbnailUrl = it.thumbnailUrl,
                    width = it.width,
                    height = it.height,
                    aspectRatio = it.aspectRatio,
                    fileName = it.fileName,
                    fileSize = it.fileSize
                )
            } ?: emptyList()
            val authorDetails = mapToAuthorDetails(post.author, currentUserId)
            mapper.toResponse(post, authorDetails, postMedia, isLiked)
        }
    }

    @Transactional(readOnly = true)
    open fun getSinglePost(postId: UUID, currentUserId: String): PostRes {
        val post = postsRepository.findByIdAndDeletedFalse(postId)
            ?: throw PostNotFoundException(postId.toString())
        val media = mediaPostRepository.findAllByPostIdOrderByPositionAsc(postId).map {
            MediaPost(
                mediaUrl = it.mediaUrl,
                mediaType = it.mediaType,
                position = it.position,
                thumbnailUrl = it.thumbnailUrl,
                width = it.width,
                height = it.height,
                aspectRatio = it.aspectRatio,
                fileName = it.fileName,
                fileSize = it.fileSize
            )
        }
        val isLiked = postLikeRepository.existsByPostIdAndUserUid(postId, currentUserId)
        val authorDetails = mapToAuthorDetails(post.author, currentUserId)
        return mapper.toResponse(post, authorDetails, media, isLiked)
    }

    @Transactional
    open fun deletePost(postId: UUID, currentUid: String) {
        val post = postsRepository.findByIdAndDeletedFalse(postId)
            ?: throw PostNotFoundException(postId.toString())
        if (post.author.uid != currentUid) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot delete this post")
        }
        post.deleted = true
    }

    @Transactional
    open fun editTextPost(postId: UUID, currentUid: String, content: String): PostsEntity {
        val post = postsRepository.findByIdAndDeletedFalse(postId)
            ?: throw PostNotFoundException(postId.toString())
        if (post.author.uid != currentUid) {
            throw ResponseStatusException(HttpStatus.FORBIDDEN, "You cannot edit this post")
        }
        if (post.postType != PostType.TEXT && post.postType != PostType.IMAGE && post.postType != PostType.VIDEO && post.postType != PostType.DOCUMENT) {
            throw ResponseStatusException(HttpStatus.BAD_REQUEST, "Only text and media posts can be edited")
        }
        post.caption = content.trim()
        return post
    }

    open fun mapToAuthorDetails(author: UserEntity, currentUserId: String): AuthorDetails {
        val isCurrentUser = author.uid == currentUserId
        return AuthorDetails(
            authorId = author.uid,
            authorName = author.name,
            authorImage = author.image ?: "",
            authorTagline = author.tagline,
            isVerified = author.isVerified,
            isCurrentUser = isCurrentUser
        )
    }
}
