package com.iotabuild.campuscircle.UserService.Models.DTOs

import com.iotabuild.campuscircle.AuraFeature.dto.AuraLevel
import com.iotabuild.campuscircle.Skills.SkillDto
import com.iotabuild.campuscircle.UserService.Models.Entity.Gender

data class BaseProfile(
    val name: String = "",
    val image: String? = null,
    val summary: String = "",
    val lookingFor: String = "",
    val tagline: String = "",
    val gender: Gender = Gender.UNSPECIFIED
)

data class Contact(
    val email: String = "",
    val phoneNumber: String = ""
)

data class Education(
    val college: String,
    val course: String,
    val specialization: String,
    val cgpa: String,
    val start: String,
    val end: String
)

/** 
 * Aura points + derived level.
 * Uses the new 5-level AuraLevel enum from AuraFeature.
 */
data class AuraInfo(
    val auraPoints: Int = 0,
    val level: AuraLevel = AuraLevel.NEWCOMER
)

data class UserProfileResponse(
    val uid: String,
    val baseProfile: BaseProfile,
    val contact: Contact,
    val education: Education?,
    val skills: List<SkillDto>,
    val isCurrentUser: Boolean,
    val githubUsername: String?,
    val aura: AuraInfo = AuraInfo(),
    val matchPreferences: List<MatchPreferenceResponse> = emptyList()
)
