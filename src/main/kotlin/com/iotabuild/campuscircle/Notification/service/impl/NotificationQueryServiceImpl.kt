package com.iotabuild.campuscircle.Notification.service.impl

import com.iotabuild.campuscircle.Common.exception.NotificationNotFoundException
import com.iotabuild.campuscircle.Common.exception.UserNotFoundException
import com.iotabuild.campuscircle.FeedService.Models.DTOs.UpvotedUserResponse
import com.iotabuild.campuscircle.FeedService.Repository.PostLikeRepository
import com.iotabuild.campuscircle.FeedService.Repository.PostsRepository
import com.iotabuild.campuscircle.Notification.dto.NotificationResponse
import com.iotabuild.campuscircle.Notification.entity.EntityType
import com.iotabuild.campuscircle.Notification.entity.NotificationType
import com.iotabuild.campuscircle.Notification.repository.NotificationRepository
import com.iotabuild.campuscircle.Notification.service.NotificationQueryService
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.UserService.Service.UserQueryService
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Service
@Transactional(readOnly = true)
class NotificationQueryServiceImpl(
    private val notificationRepository: NotificationRepository,
    private val userRepository: UserRepository,
    private val userQueryService: UserQueryService,
    private val postsRepository: PostsRepository,
    private val postLikeRepository: PostLikeRepository
) : NotificationQueryService {

    override fun getNotifications(
        uid: String,
        page: Int,
        size: Int
    ): Page<NotificationResponse> {

        val pageable = PageRequest.of(page, size, Sort.by(Sort.Direction.DESC, "createdAt"))
        val notifications = notificationRepository.findByReceiverUidOrderByCreatedAtDesc(uid, pageable)

        // Gather distinct sender UIDs and build a user map
        val senderIds = notifications.content.map { it.senderUid }.distinct()
        val users = userRepository.findAllById(senderIds)
        val userMap = users.associateBy { it.uid }

        // Gather IDs of POST-entity notifications to batch-fetch post summaries
        val postEntityIds = notifications.content
            .filter { it.entityType == EntityType.POST }
            .map { it.entityId }
            .distinct()

        val postSummaryMap = if (postEntityIds.isNotEmpty()) {
            postsRepository.findPostSummariesByIdIn(postEntityIds)
                .associateBy { it.getId() }
        } else {
            emptyMap()
        }

        // Gather IDs of LIKE+POST notifications to batch-fetch upvoters
        val likePostEntityIds = notifications.content
            .filter { it.type == NotificationType.LIKE && it.entityType == EntityType.POST }
            .map { it.entityId }
            .distinct()

        val upvotersMap: Map<UUID, List<UpvotedUserResponse>> = if (likePostEntityIds.isNotEmpty()) {
            val upvoterRows = postLikeRepository.findUpvotersByPostIdIn(likePostEntityIds)
            val grouped = mutableMapOf<UUID, MutableList<UpvotedUserResponse>>()
            for (row in upvoterRows) {
                grouped.getOrPut(row.getPostId()) { mutableListOf() }
                    .add(UpvotedUserResponse(
                        uid = row.getUid(),
                        name = row.getName(),
                        image = row.getImage(),
                        about = row.getAbout(),
                        tagline = row.getTagline()
                    ))
            }
            grouped
        } else {
            emptyMap()
        }

        val mapped: List<NotificationResponse> = notifications.content.map { notification ->
            val sender = userMap[notification.senderUid]
                ?: throw UserNotFoundException(notification.senderUid)

            val postSummary = postSummaryMap[notification.entityId]
            val postTitle = postSummary?.getCaption()
            val postThumbnail = postSummary?.getThumbnailUrl() ?: postSummary?.getMediaUrl()

            val upvoters: List<UpvotedUserResponse> =
                if (notification.type == NotificationType.LIKE && notification.entityType == EntityType.POST) {
                    upvotersMap[notification.entityId] ?: emptyList()
                } else {
                    emptyList()
                }

            NotificationResponse(
                id = notification.id,
                entityId = notification.entityId,
                deepLink = notification.deepLink,
                note = notification.note,
                senderUid = sender.uid,
                senderName = sender.name,
                senderImage = sender.image,
                entityType = notification.entityType,
                type = notification.type,
                isRead = notification.isRead,
                createdAt = notification.createdAt.toString(),
                postTitle = postTitle,
                postThumbnail = postThumbnail,
                title = postTitle,
                upvoters = upvoters
            )
        }

        return PageImpl(mapped, pageable, notifications.totalElements)
    }

    override fun unreadCount(uid: String): Long {
        return notificationRepository.countByReceiverUidAndIsReadFalse(uid)
    }

    override fun getNotification(uid: String, notificationId: Long): NotificationResponse {
        val notification = notificationRepository.findByIdAndReceiverUid(notificationId, uid)
            ?: throw NotificationNotFoundException(notificationId)

        val sender = userQueryService.getUserOrThrow(notification.senderUid)

        val postSummary = if (notification.entityType == EntityType.POST) {
            postsRepository.findPostSummariesByIdIn(listOf(notification.entityId)).firstOrNull()
        } else null

        val postTitle = postSummary?.getCaption()
        val postThumbnail = postSummary?.getThumbnailUrl() ?: postSummary?.getMediaUrl()

        val upvoters: List<UpvotedUserResponse> =
            if (notification.type == NotificationType.LIKE && notification.entityType == EntityType.POST) {
                postLikeRepository.findAllUpvotersByPostId(notification.entityId)
            } else {
                emptyList()
            }

        return NotificationResponse(
            id = notification.id,
            entityId = notification.entityId,
            deepLink = notification.deepLink,
            note = notification.note,
            senderUid = sender.uid,
            senderName = sender.name,
            senderImage = sender.image,
            entityType = notification.entityType,
            type = notification.type,
            isRead = notification.isRead,
            createdAt = notification.createdAt.toString(),
            postTitle = postTitle,
            postThumbnail = postThumbnail,
            title = postTitle,
            upvoters = upvoters
        )
    }
}
