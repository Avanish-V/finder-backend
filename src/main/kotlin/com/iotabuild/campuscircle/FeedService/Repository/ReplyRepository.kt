package com.iotabuild.campuscircle.FeedService.Repository

import com.iotabuild.campuscircle.FeedService.Models.Entity.ReplyEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface ReplyRepository : JpaRepository<ReplyEntity, UUID> {

    fun findAllByPostIdAndParentIsNullAndDeletedFalseOrderByCreatedAtAsc(postId: UUID): List<ReplyEntity>

    fun findAllByParentIdAndDeletedFalseOrderByCreatedAtAsc(parentId: UUID): List<ReplyEntity>

    fun findByParentIdAndDeletedFalseOrderByCreatedAtAsc(parentId: UUID): List<ReplyEntity>

    fun findByIdAndDeletedFalse(id: UUID): ReplyEntity?

    fun countByPostIdAndDeletedFalse(postId: UUID): Long

    @Query(
        """
        SELECT r.parent.id AS parentId, COUNT(r.id) AS count
        FROM ReplyEntity r
        WHERE r.parent.id IN :parentIds AND r.deleted = false
        GROUP BY r.parent.id
        """
    )
    fun countChildrenByParentIds(@Param("parentIds") parentIds: List<UUID>): List<ReplyChildCountProjection>
}

interface ReplyChildCountProjection {
    fun getParentId(): UUID
    fun getCount(): Long
}
