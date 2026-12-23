package com.iotabuild.campuscircle.CollabService.Repository

import com.iotabuild.campuscircle.CollabService.Models.CollabEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface CollabRepository : JpaRepository<CollabEntity, UUID> {

    fun findAllByOrderByCreatedAtDesc(pageable: Pageable): Page<CollabEntity>
    fun findByCollabTypeOrderByCreatedAtDesc(collabType: String, pageable: Pageable): Page<CollabEntity>
    fun findByStatusOrderByCreatedAtDesc(status: com.iotabuild.campuscircle.CollabService.Models.ProjectStatus, pageable: Pageable): Page<CollabEntity>
    fun findAllByAuthorUidOrderByCreatedAtDesc(authorUid: String): List<CollabEntity>

    @Query(
        value = """
            SELECT DISTINCT c.* FROM collabs c
            WHERE (
                LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                OR EXISTS (
                    SELECT 1 FROM jsonb_array_elements_text(c.skills) skill 
                    WHERE LOWER(skill) LIKE LOWER(CONCAT('%', :query, '%'))
                )
                OR EXISTS (
                    SELECT 1 FROM recruitment_roles rr 
                    WHERE rr.collab_id = c.id 
                    AND rr.is_active = true
                    AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(rr.required_skills) rskill 
                        WHERE LOWER(rskill) LIKE LOWER(CONCAT('%', :query, '%'))
                    )
                )
            )
            ORDER BY c.created_at DESC
        """,
        countQuery = """
            SELECT COUNT(DISTINCT c.id) FROM collabs c
            WHERE (
                LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                OR EXISTS (
                    SELECT 1 FROM jsonb_array_elements_text(c.skills) skill 
                    WHERE LOWER(skill) LIKE LOWER(CONCAT('%', :query, '%'))
                )
                OR EXISTS (
                    SELECT 1 FROM recruitment_roles rr 
                    WHERE rr.collab_id = c.id 
                    AND rr.is_active = true
                    AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(rr.required_skills) rskill 
                        WHERE LOWER(rskill) LIKE LOWER(CONCAT('%', :query, '%'))
                    )
                )
            )
        """,
        nativeQuery = true
    )
    fun searchCollabs(@Param("query") query: String, pageable: Pageable): Page<CollabEntity>

    @Query(
        value = """
            SELECT DISTINCT c.* FROM collabs c
            WHERE c.collab_type = :collabType
            AND (
                LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                OR EXISTS (
                    SELECT 1 FROM jsonb_array_elements_text(c.skills) skill 
                    WHERE LOWER(skill) LIKE LOWER(CONCAT('%', :query, '%'))
                )
                OR EXISTS (
                    SELECT 1 FROM recruitment_roles rr 
                    WHERE rr.collab_id = c.id 
                    AND rr.is_active = true
                    AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(rr.required_skills) rskill 
                        WHERE LOWER(rskill) LIKE LOWER(CONCAT('%', :query, '%'))
                    )
                )
            )
            ORDER BY c.created_at DESC
        """,
        countQuery = """
            SELECT COUNT(DISTINCT c.id) FROM collabs c
            WHERE c.collab_type = :collabType
            AND (
                LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                OR EXISTS (
                    SELECT 1 FROM jsonb_array_elements_text(c.skills) skill 
                    WHERE LOWER(skill) LIKE LOWER(CONCAT('%', :query, '%'))
                )
                OR EXISTS (
                    SELECT 1 FROM recruitment_roles rr 
                    WHERE rr.collab_id = c.id 
                    AND rr.is_active = true
                    AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(rr.required_skills) rskill 
                        WHERE LOWER(rskill) LIKE LOWER(CONCAT('%', :query, '%'))
                    )
                )
            )
        """,
        nativeQuery = true
    )
    fun searchCollabsByType(@Param("collabType") collabType: String, @Param("query") query: String, pageable: Pageable): Page<CollabEntity>

    @Query(
        value = """
            SELECT DISTINCT c.* FROM collabs c
            WHERE c.status = :status
            AND (
                LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                OR EXISTS (
                    SELECT 1 FROM jsonb_array_elements_text(c.skills) skill 
                    WHERE LOWER(skill) LIKE LOWER(CONCAT('%', :query, '%'))
                )
                OR EXISTS (
                    SELECT 1 FROM recruitment_roles rr 
                    WHERE rr.collab_id = c.id 
                    AND rr.is_active = true
                    AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(rr.required_skills) rskill 
                        WHERE LOWER(rskill) LIKE LOWER(CONCAT('%', :query, '%'))
                    )
                )
            )
            ORDER BY c.created_at DESC
        """,
        countQuery = """
            SELECT COUNT(DISTINCT c.id) FROM collabs c
            WHERE c.status = :status
            AND (
                LOWER(c.title) LIKE LOWER(CONCAT('%', :query, '%'))
                OR EXISTS (
                    SELECT 1 FROM jsonb_array_elements_text(c.skills) skill 
                    WHERE LOWER(skill) LIKE LOWER(CONCAT('%', :query, '%'))
                )
                OR EXISTS (
                    SELECT 1 FROM recruitment_roles rr 
                    WHERE rr.collab_id = c.id 
                    AND rr.is_active = true
                    AND EXISTS (
                        SELECT 1 FROM jsonb_array_elements_text(rr.required_skills) rskill 
                        WHERE LOWER(rskill) LIKE LOWER(CONCAT('%', :query, '%'))
                    )
                )
            )
        """,
        nativeQuery = true
    )
    fun searchCollabsByStatus(@Param("status") status: String, @Param("query") query: String, pageable: Pageable): Page<CollabEntity>
}
