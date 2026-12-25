package com.iotabuild.campuscircle.UserService.Models.Entity

import com.fasterxml.jackson.annotation.JsonManagedReference
import com.iotabuild.campuscircle.Skills.SkillDto
import jakarta.persistence.*
import org.hibernate.annotations.JdbcTypeCode
import java.time.Instant

@Entity
@Table(name = "users")
class UserEntity(

    @Id
    @Column(name = "id")
    val uid: String = "",   // Firebase UID as PK
    val email: String = "",
    var name: String = "",
    var image: String? = null,
    @Column(columnDefinition = "TEXT")
    var summary: String = "",
    @Column(columnDefinition = "TEXT")
    var lookingFor: String = "",
    var tagline: String = "",
    var phoneNumber: String = "",

    @Enumerated(EnumType.STRING)
    var gender: Gender = Gender.UNSPECIFIED,

    @OneToOne(mappedBy = "user", cascade = [CascadeType.ALL], fetch = FetchType.LAZY)
    @JsonManagedReference
    var education: EducationEntity? = null,

    @Column(name = "is_verified")
    var isVerified: Boolean = false,

    @Column(name = "github_username", unique = true)
    var githubUsername: String? = null,

    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    var skills: List<SkillDto> = mutableListOf(),

    @Column(name = "fcm_token")
    var fcmToken: String? = null,

    /** Total aura points accumulated by the user. */
    @Column(name = "aura_points", nullable = false)
    var auraPoints: Int = 0,

    @Column(name = "created_at")
    var createdAt: Instant? = null,

    @Column(name = "last_active_at")
    var lastActiveAt: Instant? = null,

    @Column(name = "app_status", nullable = false)
    var appStatus: String = "ACTIVE"

)

enum class Gender { MALE, FEMALE, OTHER, UNSPECIFIED }
