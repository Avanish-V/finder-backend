package com.iotabuild.campuscircle.voice.common.model

enum class RoomVisibility {
    PUBLIC,
    PRIVATE
}

enum class RoomStatus {
    CREATING,
    ACTIVE,
    ENDING,
    ENDED,
    FAILED;

    fun canTransitionTo(target: RoomStatus): Boolean = when (this) {
        CREATING -> target == ACTIVE || target == FAILED || target == ENDED
        ACTIVE -> target == ENDING || target == ENDED || target == FAILED
        ENDING -> target == ENDED || target == FAILED
        ENDED, FAILED -> false
    }

    fun isTerminal(): Boolean = this == ENDED || this == FAILED
}

enum class ParticipantRole {
    HOST,
    PARTICIPANT
}

enum class ParticipantStatus {
    JOINING,
    CONNECTED,
    LEFT,
    KICKED,
    BANNED,
    FAILED;

    fun isOccupyingSlot(): Boolean = this == JOINING || this == CONNECTED
}

enum class StageStatus {
    WAITING,
    ON_STAGE
}

enum class TransportStatus {
    CONNECTING,
    CONNECTED,
    RECONNECTING,
    DISCONNECTED
}

enum class ReportCategory {
    HARASSMENT,
    HATE_SPEECH,
    SPAM,
    INAPPROPRIATE_AUDIO,
    OTHER
}

enum class ReportStatus {
    OPEN,
    UNDER_REVIEW,
    RESOLVED,
    DISMISSED
}

enum class VoiceEventType {
    ROOM_CREATED,
    ROOM_ACTIVATED,
    ROOM_ENDING,
    ROOM_ENDED,
    ROOM_FAILED,
    ROOM_UPDATED,
    ROOM_SOFT_DELETED,
    PARTICIPANT_JOINING,
    PARTICIPANT_CONNECTED,
    PARTICIPANT_LEFT,
    PARTICIPANT_APPROVED_TO_STAGE,
    PARTICIPANT_MOVED_TO_WAITING,
    PARTICIPANT_MUTED,
    PARTICIPANT_UNMUTED,
    PARTICIPANT_KICKED,
    PARTICIPANT_BANNED,
    PARTICIPANT_UNBANNED,
    PARTICIPANT_REPORTED,
    HAND_RAISED,
    HAND_LOWERED,
    HOST_DISCONNECTED,
    HOST_RECONNECTED,
    RESERVATION_EXPIRED
}
