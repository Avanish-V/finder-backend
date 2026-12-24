package com.iotabuild.campuscircle.voice.participant.domain

import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.StageStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "voice_room_participants")
class VoiceRoomParticipantEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "room_id", nullable = false)
    val roomId: UUID,

    @Column(name = "user_id", nullable = false, length = 255)
    val userId: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    var role: ParticipantRole,

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    var status: ParticipantStatus,

    @Enumerated(EnumType.STRING)
    @Column(name = "stage_status", nullable = false, length = 16)
    var stageStatus: StageStatus = StageStatus.WAITING,

    @Enumerated(EnumType.STRING)
    @Column(name = "transport_status", nullable = false, length = 16)
    var transportStatus: TransportStatus = TransportStatus.CONNECTING,

    @Column(name = "is_muted", nullable = false)
    var isMuted: Boolean = false,

    @Column(name = "hand_raised", nullable = false)
    var handRaised: Boolean = false,

    @Column(name = "hand_raised_at")
    var handRaisedAt: Instant? = null,

    @Column(name = "livekit_identity", nullable = false, length = 255)
    val livekitIdentity: String,

    @Column(name = "joined_at")
    var joinedAt: Instant? = null,

    @Column(name = "left_at")
    var leftAt: Instant? = null,

    @Column(name = "reservation_expires_at")
    var reservationExpiresAt: Instant? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
)
