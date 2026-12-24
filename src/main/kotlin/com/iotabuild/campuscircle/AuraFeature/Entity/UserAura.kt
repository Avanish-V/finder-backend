package com.iotabuild.campuscircle.AuraFeature.Entity

import jakarta.persistence.*
import java.time.Instant
import java.time.LocalDate

/**
 * Stores Aura metadata: streaks and appreciation credits.
 * The actual aura points balance is in UserEntity.auraPoints.
 */
@Entity
@Table(
    name = "user_aura",
    indexes = [
        Index(name = "idx_user_aura_updated_at", columnList = "updated_at"),
        Index(name = "idx_user_aura_last_login", columnList = "last_login_date")
    ]
)
data class UserAura(
    @Id
    @Column(name = "user_id")
    val userId: String,

    @Column(name = "current_streak", nullable = false)
    var currentStreak: Int = 0,

    @Column(name = "longest_streak", nullable = false)
    var longestStreak: Int = 0,

    @Column(name = "last_login_date")
    var lastLoginDate: LocalDate? = null,

    @Column(name = "last_milestone_streak", nullable = false)
    var lastMilestoneStreak: Int = 0,

    @Column(name = "daily_appreciation_credits", nullable = false)
    var dailyAppreciationCredits: Int = 3,

    @Column(name = "credits_reset_date")
    var creditsResetDate: LocalDate? = null,

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
)
