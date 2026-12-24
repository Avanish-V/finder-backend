package com.iotabuild.campuscircle.AuraFeature.dto

enum class AuraTransactionType {

    DAILY_CHECK_IN,

    PROFILE_COMPLETED,

    POST_CREATED,

    POST_APPRECIATION_RECEIVED,

    COMMENT_APPRECIATION_RECEIVED,

    STREAK_7_DAY,

    STREAK_30_DAY,

    STREAK_100_DAY,

    // Legacy types - kept for backward compatibility
    REPLY_CREATED,
    POST_LIKED,
    REPLY_LIKED,
    OPPORTUNITY_CREATED,
    AURA_SPENT,

    ADMIN_ADJUSTMENT,
    
    MODERATION_REVERSAL;

    companion object {
        // Legacy mapping
        val DAILY_LOGIN = DAILY_CHECK_IN
    }
}