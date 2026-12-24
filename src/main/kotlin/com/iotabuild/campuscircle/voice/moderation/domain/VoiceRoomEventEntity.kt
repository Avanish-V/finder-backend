package com.iotabuild.campuscircle.voice.moderation.domain

import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import jakarta.persistence.*
import org.hibernate.annotations.JdbcTypeCode
import org.hibernate.type.SqlTypes
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "voice_room_events")
class VoiceRoomEventEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "room_id", nullable = false)
    val roomId: UUID,

    @Column(name = "actor_id", length = 255)
    val actorId: String? = null,

    @Column(name = "target_id", length = 255)
    val targetId: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 64)
    val eventType: VoiceEventType,

    @Column(name = "metadata", columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    val metadata: Map<String, Any?>? = null,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()
)
