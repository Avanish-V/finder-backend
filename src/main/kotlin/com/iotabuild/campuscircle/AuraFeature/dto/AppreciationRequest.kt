package com.iotabuild.campuscircle.AuraFeature.dto

import com.iotabuild.campuscircle.AuraFeature.Entity.AppreciationTargetType

data class AppreciationRequest(
    val targetType: AppreciationTargetType,
    val targetId: String,
    val message: String? = null
) {
    init {
        require(targetId.isNotBlank()) { "Target ID is required" }
        message?.let { 
            require(it.length <= 500) { "Message cannot exceed 500 characters" }
        }
    }
}

data class AppreciationResponse(
    val appreciationId: String,
    val senderId: String,
    val receiverId: String,
    val targetType: AppreciationTargetType,
    val targetId: String,
    val pointsAwarded: Int,
    val remainingCredits: Int,
    val message: String?
)

data class AppreciationCreditsResponse(
    val available: Int,
    val total: Int,
    val usedToday: Int,
    val resetsAt: String
)
