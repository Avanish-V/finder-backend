package com.iotabuild.campuscircle.voice.common.exception

import java.util.UUID

sealed class VoiceDomainException(
    val errorCode: String,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause)

class VoiceRoomNotFoundException(roomId: UUID) :
    VoiceDomainException("ROOM_NOT_FOUND", "Voice room not found: $roomId")

class VoiceRoomEndedException(roomId: UUID) :
    VoiceDomainException("ROOM_NOT_ACTIVE", "Voice room is not active: $roomId")

class VoiceRoomNotActiveException(roomId: UUID) :
    VoiceDomainException("ROOM_NOT_ACTIVE", "Voice room is not active: $roomId")

class VoiceRoomFullException(roomId: UUID, capacity: Int) :
    VoiceDomainException("ROOM_FULL", "Voice room $roomId is full (capacity $capacity)")

class VoiceRoomAccessDeniedException(message: String = "Access denied to voice room") :
    VoiceDomainException("ROOM_ACCESS_DENIED", message)

class VoiceRoomAlreadyJoinedException(roomId: UUID, userId: String) :
    VoiceDomainException("ALREADY_JOINED", "User $userId already has an active session in room $roomId")

class VoiceParticipantNotFoundException(roomId: UUID, userId: String) :
    VoiceDomainException("PARTICIPANT_NOT_FOUND", "Participant $userId not found in voice room $roomId")

class VoiceParticipantNotWaitingException(roomId: UUID, userId: String) :
    VoiceDomainException("PARTICIPANT_NOT_WAITING", "Participant $userId is not in the waiting area of room $roomId")

class VoiceParticipantBannedException(roomId: UUID, userId: String) :
    VoiceDomainException("PARTICIPANT_BANNED", "User $userId is banned from voice room $roomId")

class VoiceHostPermissionRequiredException(message: String = "Only the room host can perform this action") :
    VoiceDomainException("NOT_ROOM_HOST", message)

class VoiceHostCannotRaiseHandException :
    VoiceDomainException("HOST_CANNOT_RAISE_HAND", "Room host cannot raise or lower hand")

class VoiceInvalidParticipantIdException(message: String = "Invalid participant identifier") :
    VoiceDomainException("INVALID_PARTICIPANT_ID", message)

class VoiceInvalidStateException(message: String, errorCode: String = "INVALID_VOICE_STATE") :
    VoiceDomainException(errorCode, message)

class LiveKitUnavailableException(message: String, cause: Throwable? = null) :
    VoiceDomainException("MEDIA_SERVICE_UNAVAILABLE", message, cause)
