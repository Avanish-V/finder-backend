package com.iotabuild.campuscircle.CollabService.Models

import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import jakarta.persistence.*
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.LocalDateTime
import java.util.UUID

enum class ProjectStatus {
    LOOKING,
    DEVELOPING,
    ONGOING,
    LIVE
}

enum class CollabRequestStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    NOT_REQUESTED
}

data class ProjectRole(
    val id: String = "",
    val roleName: String = "",
    val description: String = ""
)

@Entity
@Table(name = "collabs")
class CollabEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @Column(nullable = false)
    var title: String = "",

    @Column(nullable = false, length = 2000)
    var description: String = "",

    @Column(nullable = false)
    var collabType: String = "",

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id", nullable = false)
    var author: UserEntity = UserEntity(),

    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    var roles: List<ProjectRole> = emptyList(),

    @Column(columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    var skills: List<String> = emptyList(),

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: ProjectStatus = ProjectStatus.LOOKING,

    @Column(name = "participants_needed")
    var participantsNeeded: Int = 1,

    var deadline: Long = 0L,

    var projectUrl: String? = null,

    var logoUrl: String? = null,

    var coverImageUrl: String? = null,

    @Column(name = "created_at", nullable = false)
    var createdAt: LocalDateTime = LocalDateTime.now(),

    @OneToMany(mappedBy = "collab", cascade = [CascadeType.ALL], orphanRemoval = true)
    var feedbacks: MutableList<CollabFeedbackEntity> = mutableListOf(),

    @OneToMany(mappedBy = "collab", cascade = [CascadeType.ALL], orphanRemoval = true)
    var connectRequests: MutableList<CollabConnectRequest> = mutableListOf()
) {
    constructor() : this(null)
}

@Entity
@Table(
    name = "collab_connect_requests",
    uniqueConstraints = [
        UniqueConstraint(columnNames = ["collab_id", "sender_id", "role_id"])
    ]
)
class CollabConnectRequest(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    var id: UUID? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "collab_id", nullable = false)
    var collab: CollabEntity = CollabEntity(),

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sender_id", nullable = false)
    var sender: UserEntity = UserEntity(),

    @Column(name = "role_id", nullable = true)
    var roleId: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var status: CollabRequestStatus = CollabRequestStatus.PENDING,

    @Column(name = "created_at")
    var createdAt: LocalDateTime = LocalDateTime.now()
) {
    constructor() : this(null)
}

data class CreateCollabRequest(
    val title: String,
    val description: String,
    val collabType: String,
    val requirements: List<String> = emptyList(),
    val roles: List<ProjectRole> = emptyList(),
    val skills: List<String> = emptyList(),
    val participantsNeeded: Int? = null,
    val deadline: Long? = null,
    val projectUrl: String? = null,
    val logoUrl: String? = null,
    val coverImageUrl: String? = null,
    val status: ProjectStatus? = ProjectStatus.LOOKING
)

data class UpdateCollabRequest(
    val title: String? = null,
    val description: String? = null,
    val requirements: List<String>? = null,
    val roles: List<ProjectRole>? = null,
    val skills: List<String>? = null,
    val participantsNeeded: Int? = null,
    val projectUrl: String? = null,
    val logoUrl: String? = null,
    val coverImageUrl: String? = null,
    val collabType: String? = null,
    val status: ProjectStatus? = null,
    val deadline: Long? = null
)

data class UpdateProjectStatusRequest(
    val status: ProjectStatus
)

data class CollabResponse(
    val id: String,
    val title: String,
    val description: String,
    val collabType: String,
    val authorName: String,
    val authorId: String,
    val isCurrentUser: Boolean,
    val authorImage: String?,
    val requirements: List<String> = emptyList(),
    val roles: List<ProjectRole> = emptyList(),
    val skills: List<String> = emptyList(),
    val timeAgo: String,
    val participantsNeeded: Int,
    val deadline: Long,
    val projectUrl: String? = null,
    val logoUrl: String? = null,
    val coverImageUrl: String? = null,
    val status: ProjectStatus = ProjectStatus.LOOKING,
    val memberImages: List<String> = emptyList(),
    val joinedMemberCount: Int = 0,
    val upvoteCount: Int = 0,
    val hasUpvoted: Boolean = false
)

data class CollabConnectRequestResponse(
    val id: String,
    val senderId: String,
    val senderName: String,
    val senderImage: String?,
    val tagline: String?,
    val roleId: String?,
    val roleName: String?,
    val status: String,
    val createdAt: String
)

data class CollabMemberResponse(
    val userId: String,
    val name: String,
    val image: String?,
    val tagline: String?,
    val role: String,
    val isLead: Boolean,
    val joinedAt: String
)
