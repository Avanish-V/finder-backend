package com.iotabuild.campuscircle.CollabService.Repository

import com.iotabuild.campuscircle.CollabService.Models.ProjectUpvote
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface ProjectUpvoteRepository : JpaRepository<ProjectUpvote, UUID> {
    
    @Query("SELECT u FROM ProjectUpvote u WHERE u.project.id = :projectId AND u.user.uid = :userUid")
    fun findByProjectIdAndUserUid(@Param("projectId") projectId: UUID, @Param("userUid") userUid: String): ProjectUpvote?
    
    @Query("DELETE FROM ProjectUpvote u WHERE u.project.id = :projectId AND u.user.uid = :userUid")
    @Modifying
    fun deleteByProjectIdAndUserUid(@Param("projectId") projectId: UUID, @Param("userUid") userUid: String): Int
    
    @Query("SELECT COUNT(u) FROM ProjectUpvote u WHERE u.project.id = :projectId")
    fun countByProjectId(@Param("projectId") projectId: UUID): Long
    
    @Query("""
        SELECT p.id as projectId, COUNT(u.id) as upvoteCount 
        FROM CollabEntity p 
        LEFT JOIN ProjectUpvote u ON u.project.id = p.id 
        WHERE p.id IN :projectIds 
        GROUP BY p.id
    """)
    fun countUpvotesByProjectIds(@Param("projectIds") projectIds: List<UUID>): List<UpvoteCountProjection>
    
    @Query("""
        SELECT u.project.id FROM ProjectUpvote u 
        WHERE u.project.id IN :projectIds AND u.user.uid = :userId
    """)
    fun findUpvotedProjectIds(@Param("projectIds") projectIds: List<UUID>, @Param("userId") userId: String): List<UUID>
}

interface UpvoteCountProjection {
    fun getProjectId(): UUID
    fun getUpvoteCount(): Long
}
