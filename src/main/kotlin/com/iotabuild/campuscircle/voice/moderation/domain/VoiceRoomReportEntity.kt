package com.iotabuild.campuscircle.voice.moderation.domain

import com.iotabuild.campuscircle.voice.common.model.ReportCategory
import com.iotabuild.campuscircle.voice.common.model.ReportStatus
import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "voice_room_reports")
class VoiceRoomReportEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "room_id", nullable = false)
    val roomId: UUID,

    @Column(name = "reporter_id", nullable = false, length = 255)
    val reporterId: String,

    @Column(name = "reported_user_id", nullable = false, length = 255)
    val reportedUserId: String,

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 64)
    val category: ReportCategory,

    @Column(name = "description", columnDefinition = "TEXT")
    val description: String? = null,

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 32)
    var status: ReportStatus = ReportStatus.OPEN,

    @Column(name = "created_at", nullable = false, updatable = false)
    val createdAt: Instant = Instant.now()
)
