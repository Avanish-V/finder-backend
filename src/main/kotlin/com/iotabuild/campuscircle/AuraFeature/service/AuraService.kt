package com.iotabuild.campuscircle.AuraFeature.service

import com.iotabuild.campuscircle.AuraFeature.Entity.AuraTransactionEntity
import com.iotabuild.campuscircle.AuraFeature.Entity.UserAura
import com.iotabuild.campuscircle.AuraFeature.dto.*
import com.iotabuild.campuscircle.AuraFeature.repository.AuraRuleRepository
import com.iotabuild.campuscircle.AuraFeature.repository.AuraTransactionRepository
import com.iotabuild.campuscircle.AuraFeature.repository.UserAuraRepository
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import jakarta.transaction.Transactional
import org.slf4j.LoggerFactory
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Core Aura service managing check-ins, streaks, rewards, and aura summary.
 */
@Service
open class AuraService(
    private val userRepository: UserRepository,
    private val userAuraRepository: UserAuraRepository,
    private val auraTransactionRepository: AuraTransactionRepository,
    private val auraRuleRepository: AuraRuleRepository,
    private val auraLevelService: AuraLevelService
) {
    private val logger = LoggerFactory.getLogger(AuraService::class.java)

    /**
     * Claim daily Aura check-in reward.
     * Updates streak, awards milestone rewards, and returns comprehensive response.
     */
    @Transactional
    open fun claimDailyAura(userId: String): AuraSummaryResponse {
        val today = LocalDate.now(ZoneOffset.UTC)
        val idempotencyKey = "daily_checkin:$userId:$today"

        // Check if already claimed today using idempotency
        val existing = auraTransactionRepository.findByIdempotencyKey(idempotencyKey)
        if (existing != null) {
            logger.debug("User $userId already claimed daily check-in for $today")
            return getAuraSummary(userId)
        }

        val user = userRepository.findById(userId).orElseThrow {
            IllegalArgumentException("User not found: $userId")
        }

        // Get or create UserAura metadata
        val userAura = userAuraRepository.findById(userId).orElse(
            UserAura(userId = userId)
        )

        // Update streak
        val previousLoginDate = userAura.lastLoginDate
        val newStreak = calculateNewStreak(previousLoginDate, today, userAura.currentStreak)
        userAura.currentStreak = newStreak
        if (newStreak > userAura.longestStreak) {
            userAura.longestStreak = newStreak
        }
        userAura.lastLoginDate = today

        // Get daily check-in reward rule
        val checkInRule = auraRuleRepository.findByCode("DAILY_CHECK_IN")
            ?: throw IllegalStateException("DAILY_CHECK_IN rule not found")

        if (!checkInRule.enabled) {
            throw IllegalStateException("Daily check-in is currently disabled")
        }

        // Award daily check-in points
        val checkInPoints = checkInRule.points
        user.auraPoints += checkInPoints

        // Create transaction
        auraTransactionRepository.save(
            AuraTransactionEntity(
                userId = userId,
                amount = checkInPoints,
                type = AuraTransactionType.DAILY_CHECK_IN,
                sourceType = "DAILY_CHECK_IN",
                sourceId = today.toString(),
                description = "Daily check-in reward",
                idempotencyKey = idempotencyKey
            )
        )

        // Check and award streak milestones
        val milestones = listOf(7, 30, 100)
        for (milestone in milestones) {
            if (newStreak == milestone && milestone > userAura.lastMilestoneStreak) {
                awardStreakMilestone(userId, user, milestone)
                userAura.lastMilestoneStreak = milestone
            }
        }

        // Save updates
        userRepository.save(user)
        userAuraRepository.save(userAura)

        logger.info("User $userId claimed daily check-in: +$checkInPoints points, streak: $newStreak")
        
        return getAuraSummary(userId)
    }

    /**
     * Award streak milestone bonus.
     */
    private fun awardStreakMilestone(userId: String, user: com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity, milestone: Int) {
        val ruleCode = "STREAK_${milestone}_DAY"
        val rule = auraRuleRepository.findByCode(ruleCode)
            ?: throw IllegalStateException("$ruleCode rule not found")

        if (!rule.enabled) {
            logger.debug("$ruleCode is disabled, skipping")
            return
        }

        val idempotencyKey = "streak_milestone:$userId:$milestone"
        
        // Check if already awarded
        if (auraTransactionRepository.findByIdempotencyKey(idempotencyKey) != null) {
            logger.debug("Milestone $milestone already awarded to $userId")
            return
        }

        user.auraPoints += rule.points

        auraTransactionRepository.save(
            AuraTransactionEntity(
                userId = userId,
                amount = rule.points,
                type = when (milestone) {
                    7 -> AuraTransactionType.STREAK_7_DAY
                    30 -> AuraTransactionType.STREAK_30_DAY
                    100 -> AuraTransactionType.STREAK_100_DAY
                    else -> AuraTransactionType.STREAK_7_DAY
                },
                sourceType = "STREAK_MILESTONE",
                sourceId = milestone.toString(),
                description = "$milestone-day streak milestone",
                idempotencyKey = idempotencyKey
            )
        )

        logger.info("User $userId reached $milestone-day streak: +${rule.points} points")
    }

    /**
     * Calculate new streak based on previous login date.
     */
    private fun calculateNewStreak(previousLoginDate: LocalDate?, today: LocalDate, currentStreak: Int): Int {
        if (previousLoginDate == null) {
            return 1
        }

        val daysSinceLastLogin = java.time.temporal.ChronoUnit.DAYS.between(previousLoginDate, today)
        return when {
            daysSinceLastLogin == 1L -> {
                // Consecutive day, increment streak
                currentStreak + 1
            }
            daysSinceLastLogin == 0L -> {
                // Same day (shouldn't happen with idempotency check)
                currentStreak
            }
            else -> {
                // Streak broken, start over
                1
            }
        }
    }

    /**
     * Get comprehensive Aura summary for a user.
     */
    @Transactional
    open fun getAuraSummary(userId: String): AuraSummaryResponse {
        val user = userRepository.findById(userId).orElseThrow {
            IllegalArgumentException("User not found: $userId")
        }

        val userAura = userAuraRepository.findById(userId).orElse(
            UserAura(userId = userId)
        )

        val levelInfo = auraLevelService.calculateLevelInfo(user.auraPoints)

        // Calculate next milestone
        val currentStreak = userAura.currentStreak
        val nextMilestone = listOf(7, 30, 100).firstOrNull { it > currentStreak }
        val nextMilestoneInfo = if (nextMilestone != null) {
            val rule = auraRuleRepository.findByCode("STREAK_${nextMilestone}_DAY")
            MilestoneInfo(
                days = nextMilestone,
                reward = rule?.points ?: 0,
                daysRemaining = nextMilestone - currentStreak
            )
        } else null

        // Check if can check in today
        val today = LocalDate.now(ZoneOffset.UTC)
        val canCheckInToday = userAura.lastLoginDate != today
        val nextCheckInDate = if (canCheckInToday) today else today.plusDays(1)

        // Refresh appreciation credits if needed
        refreshAppreciationCreditsIfNeeded(userAura, today)

        return AuraSummaryResponse(
            auraPoints = user.auraPoints,
            level = levelInfo,
            streak = StreakInfo(
                current = userAura.currentStreak,
                longest = userAura.longestStreak,
                lastLoginDate = userAura.lastLoginDate,
                nextMilestone = nextMilestoneInfo
            ),
            appreciationCredits = AppreciationCreditsInfo(
                available = userAura.dailyAppreciationCredits,
                total = 3, // Configurable default
                resetsAt = today.plusDays(1)
            ),
            canCheckInToday = canCheckInToday,
            nextCheckInDate = nextCheckInDate
        )
    }

    /**
     * Get paginated transaction history for a user.
     */
    fun getTransactionHistory(userId: String, pageable: Pageable): Page<AuraTransactionEntity> {
        return auraTransactionRepository.findByUserIdOrderByCreatedAtDesc(userId, pageable)
    }

    /**
     * Refresh appreciation credits if a new day has started.
     */
    private fun refreshAppreciationCreditsIfNeeded(userAura: UserAura, today: LocalDate) {
        if (userAura.creditsResetDate == null || userAura.creditsResetDate!!.isBefore(today)) {
            userAura.dailyAppreciationCredits = 3 // Default, should be configurable
            userAura.creditsResetDate = today
            userAuraRepository.save(userAura)
        }
    }
}
