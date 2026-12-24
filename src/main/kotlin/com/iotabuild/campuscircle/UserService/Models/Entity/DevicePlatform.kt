package com.iotabuild.campuscircle.UserService.Models.Entity

import jakarta.persistence.*
import java.time.Instant

enum class DevicePlatform {
    ANDROID,
    IOS,
    WEB
}

@Entity
@Table(
    name = "device_tokens",
    uniqueConstraints = [
        UniqueConstraint(name = "uk_device_tokens_fcm_token", columnNames = ["fcm_token"])
    ],
    indexes = [
        Index(name = "idx_device_tokens_user_id", columnList = "user_id"),
        Index(name = "idx_device_tokens_last_seen_at", columnList = "last_seen_at")
    ]
)
class DeviceToken(
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", nullable = false)
    var user: UserEntity,

    @Column(nullable = false)
    var fcmToken: String,

    @Column
    var deviceId: String? = null,

    @Column
    var appVersion: String? = null,

    @Column(nullable = false)
    var isActive: Boolean = true,

    @Column(nullable = false)
    var lastSeenAt: Instant = Instant.now(),

    @Column(nullable = false)
    var createdAt: Instant = Instant.now(),

    @Column(nullable = false)
    var updatedAt: Instant = Instant.now()
) {
    @PreUpdate
    fun onUpdate() {
        updatedAt = Instant.now()
    }

    constructor() : this(
        user = UserEntity(),
        fcmToken = ""
    )
}
