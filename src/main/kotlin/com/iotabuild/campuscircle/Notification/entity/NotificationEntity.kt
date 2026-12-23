package com.iotabuild.campuscircle.Notification.entity

import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

@Entity
@Table(
    name = "notifications",
    indexes = [
        Index(name = "idx_receiver", columnList = "receiver_uid"),
        Index(name = "idx_receiver_read", columnList = "receiver_uid,is_read"),
        Index(name = "idx_receiver_created", columnList = "receiver_uid,created_at")
    ]
)
class NotificationEntity(

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long = 0,

    @Column(name = "receiver_uid", nullable = false)
    var receiverUid: String,

    @Column(name = "sender_uid", nullable = false)
    var senderUid: String,

    @Enumerated(EnumType.STRING)
    var type: NotificationType,

    @Enumerated(EnumType.STRING)
    var entityType: EntityType,

    @Column(name = "entity_id", nullable = false)
    var entityId: UUID,

    var deepLink: String? = null,

    var note: String? = null,

    @Column(name = "is_read")
    var isRead: Boolean = false,

    @Column(name = "created_at")
    var createdAt: Instant = Instant.now()
) {
    constructor() : this(0, "", "", NotificationType.SYSTEM, EntityType.POST, UUID.randomUUID())
}
