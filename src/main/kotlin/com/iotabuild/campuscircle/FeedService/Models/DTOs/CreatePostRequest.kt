package com.iotabuild.campuscircle.FeedService.Models.DTOs

import com.iotabuild.campuscircle.FeedService.Models.Entity.PostType
import com.iotabuild.campuscircle.FeedService.Service.MediaPost

data class AuthorDetails(
    val authorId: String = "",
    val authorName: String = "",
    val authorImage: String = "",
    val authorTagline: String = "",
    val isVerified: Boolean = false,
    val isCurrentUser: Boolean = false
)

data class PostResponse(
    val postId: Long,
    val authorDetails: AuthorDetails? = null,
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
    val postType: PostType,
    val text: String? = null,
    val mediaPost: List<MediaPost> = emptyList(),
    val likes: Long = 0,
    val isLiked: Boolean = false,
    val comments: Long = 0
)
