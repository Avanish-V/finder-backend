package com.iotabuild.campuscircle.voice.room.domain

import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "voice_rooms")
class VoiceRoomEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "title", nullable = false, length = 120)
    var title: String,

    @Column(name = "description", columnDefinition = "TEXT")
    var description: String? = null,

    @Column(name = "created_by", nullable = false, length = 255)
    val createdBy: String,

    @Column(name = "livekit_room_name", nullable = false, unique = true, length = 128)
    val livekitRoomName: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "visibility", nullable = false, length = 16)
    var visibility: RoomVisibility,

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: RoomStatus = RoomStatus.CREATING,

    @Column(name = "capacity", nullable = false)
    var capacity: Int = 20,

    @Column(name = "host_disconnected_at")
    var hostDisconnectedAt: Instant? = null,

    @Column(name = "is_deleted", nullable = false)
    var isDeleted: Boolean = false,

    @Column(name = "deleted_at")
    var deletedAt: Instant? = null,

    @Column(name = "deleted_by", length = 255)
    var deletedBy: String? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now(),

    @Column(name = "ended_at")
    var endedAt: Instant? = null
)
