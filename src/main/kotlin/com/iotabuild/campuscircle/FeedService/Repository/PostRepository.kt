package com.iotabuild.campuscircle.FeedService.Repository

import com.iotabuild.campuscircle.FeedService.Models.DTOs.PostNotificationSummaryProjection
import com.iotabuild.campuscircle.FeedService.Models.Entity.PostsEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface PostsRepository : JpaRepository<PostsEntity, UUID> {
    fun findAllByDeletedFalse(pageable: Pageable): Page<PostsEntity>

    fun findByAuthorUidAndDeletedFalseOrderByCreatedAtDesc(
        authorUid: String,
        pageable: Pageable
    ): Page<PostsEntity>

    fun findByIdAndDeletedFalse(id: UUID): PostsEntity?

    @Query("""
        SELECT p.id AS id, p.caption AS caption, m.thumbnailUrl AS thumbnailUrl, m.mediaUrl AS mediaUrl
        FROM PostsEntity p
        LEFT JOIN FeedMediaEntity m ON m.post.id = p.id AND m.position = 0
        WHERE p.id IN :postIds
    """)
    fun findPostSummariesByIdIn(@Param("postIds") postIds: Collection<UUID>): List<PostNotificationSummaryProjection>
}
