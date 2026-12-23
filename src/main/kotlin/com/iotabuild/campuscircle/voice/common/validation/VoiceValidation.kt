package com.iotabuild.campuscircle.voice.common.validation

import com.iotabuild.campuscircle.voice.common.model.RoomStatus

object VoiceValidation {
    const val MIN_TITLE_LENGTH = 3
    const val MAX_TITLE_LENGTH = 120
    const val MAX_DESCRIPTION_LENGTH = 500
    const val MIN_CAPACITY = 2
    const val MAX_CAPACITY = 20
    const val DEFAULT_CAPACITY = 20
    val ALLOWED_REACTIONS = setOf("👍", "❤️", "😂", "👏", "🔥", "🎉", "😮", "🙌")

    fun normalizeAndValidateTitle(rawTitle: String?): String {
        val trimmed = rawTitle?.trim() ?: ""
        require(trimmed.length in MIN_TITLE_LENGTH..MAX_TITLE_LENGTH) {
            "Room title must be between $MIN_TITLE_LENGTH and $MAX_TITLE_LENGTH characters"
        }
        return trimmed
    }

    fun normalizeAndValidateDescription(rawDescription: String?): String? {
        val trimmed = rawDescription?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        require(trimmed.length <= MAX_DESCRIPTION_LENGTH) {
            "Room description must not exceed $MAX_DESCRIPTION_LENGTH characters"
        }
        return trimmed
    }

    fun validateCapacity(capacity: Int) {
        require(capacity in MIN_CAPACITY..MAX_CAPACITY) {
            "Room capacity must be between $MIN_CAPACITY and $MAX_CAPACITY"
        }
    }

    fun validateTransition(current: RoomStatus, target: RoomStatus) {
        require(current.canTransitionTo(target)) {
            "Invalid room status transition from $current to $target"
        }
    }
}
