package com.iotabuild.campuscircle.CollabService.Models

import jakarta.persistence.*
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.LocalDateTime
import java.util.UUID

@Entity
@Table(name = "recruitment_roles")
class RecruitmentRole(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @Column(name = "collab_id", nullable = false)
    var collabId: UUID = UUID.randomUUID(),

    @Column(name = "role_title", nullable = false)
    var roleTitle: String = "",

    @Column(name = "role_description", nullable = false, length = 1000)
    var roleDescription: String = "",

    @Column(name = "required_skills", columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    var requiredSkills: List<String> = emptyList(),

    @Column(name = "is_active", nullable = false)
    var isActive: Boolean = true,

    @Column(name = "created_at", nullable = false)
    var createdAt: LocalDateTime = LocalDateTime.now(),

    @Column(name = "updated_at")
    var updatedAt: LocalDateTime? = null
) {
    constructor() : this(null)
}

data class CreateRecruitmentRoleRequest(
    val roleTitle: String,
    val roleDescription: String,
    val requiredSkills: List<String>
)

data class UpdateRecruitmentRoleRequest(
    val roleTitle: String? = null,
    val roleDescription: String? = null,
    val requiredSkills: List<String>? = null
)

data class RecruitmentRoleResponse(
    val id: String,
    val collabId: String,
    val roleTitle: String,
    val roleDescription: String,
    val requiredSkills: List<String>,
    val isActive: Boolean,
    val createdAt: String,
    val applicationsCount: Int = 0
)
