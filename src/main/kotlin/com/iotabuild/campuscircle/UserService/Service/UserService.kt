package com.iotabuild.campuscircle.UserService.Service

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.AuraFeature.dto.AuraLevel
import com.iotabuild.campuscircle.Connections.repository.ConnectionRepository
import com.iotabuild.campuscircle.Skills.SkillDto
import com.iotabuild.campuscircle.UserService.Models.DTOs.*
import com.iotabuild.campuscircle.UserService.Models.Entity.EducationEntity
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Models.Entity.UserMatchPreferenceEntity
import com.iotabuild.campuscircle.UserService.Repository.CampusRepository
import com.iotabuild.campuscircle.UserService.Repository.MatchPreferenceRepository
import com.iotabuild.campuscircle.UserService.Repository.UserMatchPreferenceRepository
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant

@Service
class UserService(
    private val userRepository: UserRepository,
    private val campusRepository: CampusRepository,
    private val connectionRepository: ConnectionRepository,
    private val userQueryService: UserQueryService,
    private val matchPreferenceRepository: MatchPreferenceRepository,
    private val userMatchPreferenceRepository: UserMatchPreferenceRepository,
    private val userActivityTouchService: UserActivityTouchService? = null
) {

    @Transactional
    fun getOrCreateUser(firebaseToken: FirebaseToken): UserEntity {
        val existing = userRepository.findById(firebaseToken.uid).orElse(null)
        if (existing != null) {
            existing.lastActiveAt = Instant.now()
            existing.appStatus = "ACTIVE"
            return userRepository.save(existing)
        }

        val now = Instant.now()
        val newUser = UserEntity(
            uid = firebaseToken.uid,
            email = firebaseToken.email ?: "",
            image = firebaseToken.picture,
            name = firebaseToken.name ?: "",
            createdAt = now,
            lastActiveAt = now,
            appStatus = "ACTIVE"
        )
        val saved = userRepository.save(newUser)
        userActivityTouchService?.recordSignupEvent(saved.uid)
        return saved
    }

    @Transactional
    fun updateFcmToken(
        uid: String,
        token: String

    ) : UserEntity{
        val user = userQueryService.getUserOrThrow(uid)
        user.fcmToken = token
        return user
    }

    @Transactional
    fun updateProfile(firebaseToken: FirebaseToken, request: BasicDetailsRequest): UserEntity {
        val user = getOrCreateUser(firebaseToken)
        user.name = request.name
        user.image = request.photo
        user.tagline = request.tagline
        user.gender = request.gender
        return userRepository.save(user)
    }

    @Transactional
    fun updateSummary(firebaseToken: FirebaseToken, summary: String): UserEntity {
        val user = getOrCreateUser(firebaseToken)
        user.summary = summary
        return userRepository.save(user)
    }

    @Transactional
    fun updateLookingFor(firebaseToken: FirebaseToken, lookingFor: String): UserEntity {
        val user = getOrCreateUser(firebaseToken)
        user.lookingFor = lookingFor
        return userRepository.save(user)
    }

    @Transactional
    fun updateCampus(firebaseToken: FirebaseToken, dto: Education): EducationEntity {
        val user = getOrCreateUser(firebaseToken)

        // ✅ Correct way: fetch by user (OneToOne relationship)
        val campus = campusRepository.findByUser(user)
            ?: EducationEntity(user = user) // create new if none exists

        // ✅ Update fields mapping from mobile Education DTO
        campus.college = dto.college
        campus.course = dto.course
        campus.specialization = dto.specialization
        campus.cgpa = dto.cgpa
        campus.courseEnd = dto.start
        campus.courseStart = dto.end

        return campusRepository.save(campus)
    }

    @Transactional
    fun updateSkills(firebaseToken: FirebaseToken, skills: List<SkillDto>): UserEntity {
        val user = getOrCreateUser(firebaseToken)
        user.skills = skills
        return userRepository.save(user)
    }

    fun getUserById(userId: String, currentUid: String? = null): UserProfileResponse? {
        val user = userRepository.findById(userId).orElse(null) ?: return null
        val match = getUserMatchPreferences(userId)
        val isCurrentUser = (currentUid != null && currentUid == userId)

        return UserProfileResponse(
            uid = user.uid,
            baseProfile = BaseProfile(
                name = user.name,
                image = user.image,
                summary = user.summary,
                lookingFor = user.lookingFor,
                tagline = user.tagline,
                gender = user.gender
            ),
            contact = Contact(
                email = user.email,
                phoneNumber = user.phoneNumber
            ),
            education = user.education?.let { campus ->
                Education(
                    college = campus.college ?: "",
                    course = campus.course ?: "",
                    specialization = campus.specialization ?: "",
                    cgpa = campus.cgpa ?: "",
                    start = campus.courseEnd ?: "",
                    end = campus.courseStart ?: ""
                )
            },
            skills = user.skills,
            isCurrentUser = isCurrentUser,
            githubUsername = user.githubUsername,
            aura = AuraInfo(
                auraPoints = user.auraPoints,
                level      = AuraLevel.fromPoints(user.auraPoints)
            ),
            matchPreferences = match
        )
    }

    @Transactional
    fun updateSkillsFromGitHub(firebaseToken: FirebaseToken, githubUsername: String): UserEntity {
        val user = getOrCreateUser(firebaseToken)

        // Check if username is already linked to another user
        val existingUser = userRepository.findByGithubUsernameIgnoreCase(githubUsername)
        if (existingUser != null && existingUser.uid != user.uid) {
            throw IllegalArgumentException("This GitHub account is already linked to another profile.")
        }
        
        val verifyUid = firebaseToken.uid
        val skillsAnalyserUrl = "http://localhost:8081/api/v1/skills/analyze?username=$githubUsername&verifyUid=$verifyUid"
        val restClient = org.springframework.web.client.RestClient.create()
        val typeRef = object : org.springframework.core.ParameterizedTypeReference<List<SkillDto>>() {}
        
        val verifiedSkills = try {
            restClient.get()
                .uri(skillsAnalyserUrl)
                .retrieve()
                .body(typeRef) ?: emptyList()
        } catch (e: Exception) {
            if (e is org.springframework.web.client.RestClientResponseException) {
                val errorBody = e.responseBodyAsString
                val map = try {
                    val mapper = com.fasterxml.jackson.databind.ObjectMapper()
                    mapper.readValue(errorBody, Map::class.java)
                } catch (ex: Exception) {
                    null
                }
                val message = map?.get("message") as? String ?: errorBody
                throw IllegalArgumentException(message)
            }
            throw IllegalArgumentException("Failed to analyze GitHub profile: ${e.message}")
        }
        
        user.githubUsername = githubUsername
        user.skills = verifiedSkills
        return userRepository.save(user)
    }

    // Match Preferences
    fun getAllMatchPreferences(): List<MatchPreferenceResponse> {
        return matchPreferenceRepository.findAllByActiveTrueOrderByIdAsc().map { entity ->
            MatchPreferenceResponse(
                id = entity.id ?: 0L,
                code = entity.code,
                title = entity.title,
                description = entity.description,
                icon = entity.icon,
                active = entity.active
            )
        }
    }

    fun getUserMatchPreferences(userId: String): List<MatchPreferenceResponse> {
        val userPreferences = userMatchPreferenceRepository.findAllByUserId(userId)
        return userPreferences.map { userPref ->
            val entity = userPref.preference
            MatchPreferenceResponse(
                id = entity.id ?: 0L,
                code = entity.code,
                title = entity.title,
                description = entity.description,
                icon = entity.icon,
                active = entity.active
            )
        }
    }

    @Transactional
    fun updateUserMatchPreferences(userId: String, preferenceIds: List<Long>): List<MatchPreferenceResponse> {
        // Delete existing preferences
        userMatchPreferenceRepository.deleteAllByUserId(userId)

        // Add new preferences
        val preferences = matchPreferenceRepository.findAllById(preferenceIds)
        val userPreferences = preferences.map { preference ->
            UserMatchPreferenceEntity(
                userId = userId,
                preference = preference
            )
        }
        userMatchPreferenceRepository.saveAll(userPreferences)

        // Return updated list
        return getUserMatchPreferences(userId)
    }
}
