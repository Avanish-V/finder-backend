package com.iotabuild.campuscircle.voice.room.dto

import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.ReportCategory
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.common.model.StageStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import java.time.Instant
import java.util.UUID

data class CreateVoiceRoomRequest(
    val title: String,
    val description: String? = null,
    val visibility: RoomVisibility = RoomVisibility.PUBLIC
)

data class UpdateVoiceRoomRequest(
    val title: String? = null,
    val description: String? = null,
    val visibility: RoomVisibility? = null
)

data class VoiceHostSummary(
    val userId: String,
    val name: String,
    val image: String?,
    val isVerified: Boolean
)

data class VoiceRoomResponse(
    val id: UUID,
    val title: String,
    val description: String?,
    val visibility: RoomVisibility,
    val status: RoomStatus,
    val capacity: Int,
    val participantCount: Int,
    val host: VoiceHostSummary,
    val isHost: Boolean,
    val myStageStatus: StageStatus? = null,
    val createdAt: Instant,
    val endedAt: Instant?
)

data class JoinVoiceRoomResponse(
    val roomId: UUID,
    val livekitUrl: String,
    val livekitRoomName: String,
    val token: String,
    val identity: String,
    val role: ParticipantRole,
    val stageStatus: StageStatus,
    val expiresAt: Instant
)

data class VoiceParticipantResponse(
    val userId: String,
    val name: String,
    val image: String?,
    val isVerified: Boolean,
    val role: ParticipantRole,
    val status: ParticipantStatus,
    val stageStatus: StageStatus,
    val transportStatus: TransportStatus,
    val isMuted: Boolean,
    val handRaised: Boolean,
    val joinedAt: Instant?
)

data class BanParticipantRequest(
    val reason: String? = null,
    val durationMinutes: Long? = null
)

data class ReactionRequest(
    val emoji: String
)

data class ReportParticipantRequest(
    val reportedUserId: String,
    val category: ReportCategory,
    val description: String? = null
)
