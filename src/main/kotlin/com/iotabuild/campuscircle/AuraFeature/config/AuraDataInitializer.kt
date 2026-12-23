package com.iotabuild.campuscircle.AuraFeature.config

import com.iotabuild.campuscircle.AuraFeature.Entity.AuraRule
import com.iotabuild.campuscircle.AuraFeature.repository.AuraRuleRepository
import org.slf4j.LoggerFactory
import org.springframework.boot.CommandLineRunner
import org.springframework.stereotype.Component

/**
 * Seeds initial Aura rules on application startup if they don't exist.
 */
@Component
class AuraDataInitializer(
    private val auraRuleRepository: AuraRuleRepository
) : CommandLineRunner {

    private val logger = LoggerFactory.getLogger(AuraDataInitializer::class.java)

    override fun run(vararg args: String?) {
        seedAuraRules()
    }

    private fun seedAuraRules() {
        val existingRules = auraRuleRepository.findAll()
        if (existingRules.isNotEmpty()) {
            logger.info("Aura rules already seeded (${existingRules.size} rules found)")
            return
        }

        val rules = listOf(
            AuraRule(
                code = "DAILY_CHECK_IN",
                name = "Daily Check-in",
                description = "Reward for daily app engagement",
                points = 10,
                dailyLimit = 1,
                enabled = true
            ),
            AuraRule(
                code = "POST_APPRECIATION_RECEIVED",
                name = "Post Appreciation Received",
                description = "Received appreciation on a post",
                points = 15,
                dailyLimit = null,
                enabled = true
            ),
            AuraRule(
                code = "COMMENT_APPRECIATION_RECEIVED",
                name = "Comment Appreciation Received",
                description = "Received appreciation on a comment",
                points = 10,
                dailyLimit = null,
                enabled = true
            ),
            AuraRule(
                code = "STREAK_7_DAY",
                name = "7-Day Streak Milestone",
                description = "Reached 7-day login streak",
                points = 50,
                dailyLimit = null,
                enabled = true
            ),
            AuraRule(
                code = "STREAK_30_DAY",
                name = "30-Day Streak Milestone",
                description = "Reached 30-day login streak",
                points = 150,
                dailyLimit = null,
                enabled = true
            ),
            AuraRule(
                code = "STREAK_100_DAY",
                name = "100-Day Streak Milestone",
                description = "Reached 100-day login streak",
                points = 500,
                dailyLimit = null,
                enabled = true
            ),
            AuraRule(
                code = "ADMIN_ADJUSTMENT",
                name = "Admin Adjustment",
                description = "Manual adjustment by administrator",
                points = 0,
                dailyLimit = null,
                enabled = true
            )
        )

        auraRuleRepository.saveAll(rules)
        logger.info("✅ Seeded ${rules.size} Aura rules successfully")
    }
}
