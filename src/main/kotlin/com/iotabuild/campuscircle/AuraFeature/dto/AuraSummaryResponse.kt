package com.iotabuild.campuscircle.AuraFeature.dto

import java.time.LocalDate

/**
 * Comprehensive Aura summary returned by GET /api/v1/aura/me
 * Contains points, level, streak, credits, and progress information.
 */
data class AuraSummaryResponse(
    val auraPoints: Int,
    val level: AuraLevelInfo,
    val streak: StreakInfo,
    val appreciationCredits: AppreciationCreditsInfo,
    val canCheckInToday: Boolean,
    val nextCheckInDate: LocalDate?
)

data class AuraLevelInfo(
    val current: String,
    val currentDisplayName: String,
    val currentMinPoints: Int,
    val next: String?,
    val nextDisplayName: String?,
    val nextMinPoints: Int?,
    val progressToNext: Int,
    val progressPercentage: Double
)

data class StreakInfo(
    val current: Int,
    val longest: Int,
    val lastLoginDate: LocalDate?,
    val nextMilestone: MilestoneInfo?
)

data class MilestoneInfo(
    val days: Int,
    val reward: Int,
    val daysRemaining: Int
)

data class AppreciationCreditsInfo(
    val available: Int,
    val total: Int,
    val resetsAt: LocalDate?
)
