package com.iotabuild.campuscircle.AuraFeature.dto

/**
 * Aura level definitions matching the product specification.
 * Five levels from Newcomer to Radiant.
 */
enum class AuraLevel(
    val displayName: String,
    val minPoints: Int,
    val maxPoints: Int?
) {
    NEWCOMER("Newcomer", 0, 149),
    SPARK("Spark", 150, 299),
    RISING("Rising", 300, 699),
    GLOWING("Glowing", 700, 1499),
    RADIANT("Radiant", 1500, null);

    companion object {
        fun fromPoints(points: Int): AuraLevel {
            return values().lastOrNull { points >= it.minPoints } ?: NEWCOMER
        }

        fun getNextLevel(currentLevel: AuraLevel): AuraLevel? {
            val currentIndex = values().indexOf(currentLevel)
            return if (currentIndex < values().size - 1) {
                values()[currentIndex + 1]
            } else null
        }
    }
}
