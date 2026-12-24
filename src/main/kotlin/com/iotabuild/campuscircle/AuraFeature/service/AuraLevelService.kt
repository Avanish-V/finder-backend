package com.iotabuild.campuscircle.AuraFeature.service

import com.iotabuild.campuscircle.AuraFeature.dto.AuraLevel
import com.iotabuild.campuscircle.AuraFeature.dto.AuraLevelInfo
import org.springframework.stereotype.Service

/**
 * Calculates Aura levels and progress based on points.
 * Uses the 5-level system from the product specification.
 */
@Service
class AuraLevelService {

    fun calculateLevelInfo(auraPoints: Int): AuraLevelInfo {
        val currentLevel = AuraLevel.fromPoints(auraPoints)
        val nextLevel = AuraLevel.getNextLevel(currentLevel)
        
        val progressToNext = if (nextLevel != null) {
            auraPoints - currentLevel.minPoints
        } else {
            0
        }
        
        val progressPercentage = if (nextLevel != null) {
            val range = nextLevel.minPoints - currentLevel.minPoints
            ((progressToNext.toDouble() / range) * 100).coerceIn(0.0, 100.0)
        } else {
            100.0
        }

        return AuraLevelInfo(
            current = currentLevel.name,
            currentDisplayName = currentLevel.displayName,
            currentMinPoints = currentLevel.minPoints,
            next = nextLevel?.name,
            nextDisplayName = nextLevel?.displayName,
            nextMinPoints = nextLevel?.minPoints,
            progressToNext = progressToNext,
            progressPercentage = progressPercentage
        )
    }
}
