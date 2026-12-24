package com.iotabuild.campuscircle.SwipeMatch.Models

import com.iotabuild.campuscircle.UserService.Models.DTOs.UserProfileResponse

/**
 * DTO representing a swipeable profile card in the matching feed
 */
data class SwipeCardDto(
    val id: String,
    val matchPercentage: Int,
    val profile: UserProfileResponse
)

/**
 * Response containing the swipe feed with profile cards
 */
data class SwipeMatchFeedResponse(
    val cards: List<SwipeCardDto> = emptyList(),
    val totalProfiles: Int = 0,
    val hasMore: Boolean = false
)

/**
 * Request for performing a swipe action on a profile
 * Mobile sends: { action?, targetUserId, roomId?, note? }
 * Backend maps: targetUserId -> profileId
 * If action is empty/null, defaults to "CONNECT" for swipe right
 */
data class SwipeActionRequest(
    val action: String = "",  // Default to empty, will be treated as CONNECT
    val targetUserId: String,
    val roomId: String? = null,
    val note: String? = null
)

/**
 * Response for swipe action matching mobile's SwipeActionResponse
 * Returns: { status, roomId }
 */
data class SwipeActionResponse(
    val status: String,
    val roomId: String
)
