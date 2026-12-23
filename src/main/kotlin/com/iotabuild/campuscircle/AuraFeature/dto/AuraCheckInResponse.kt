package com.iotabuild.campuscircle.AuraFeature.dto

import com.iotabuild.campuscircle.UserService.Models.DTOs.AuraInfo

/**
 * Response from POST /api/v1/aura/daily-checkin.
 * For backward compatibility, we maintain the old structure
 * but clients should migrate to the full AuraSummaryResponse.
 */
data class AuraCheckInResponse(
    val aura: AuraInfo,
    val pointsEarnedToday: Int,
    val streak: Int? = null,
    val milestoneReached: Int? = null
)
