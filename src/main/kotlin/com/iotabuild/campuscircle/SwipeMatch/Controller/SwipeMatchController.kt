package com.iotabuild.campuscircle.SwipeMatch.Controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeActionRequest
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeActionResponse
import com.iotabuild.campuscircle.SwipeMatch.Models.SwipeMatchFeedResponse
import com.iotabuild.campuscircle.SwipeMatch.Service.SwipeMatchService
import jakarta.servlet.http.HttpServletRequest
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.*

/**
 * REST Controller for swipe matching functionality
 * Handles profile card feed retrieval and swipe actions
 */
@CrossOrigin(origins = ["*"])
@RestController
@RequestMapping("/api/v1/explore/swipe-match")
class SwipeMatchController(
    private val swipeMatchService: SwipeMatchService
) {

    /**
     * GET endpoint to retrieve swipeable profile cards
     */
    @GetMapping("/cards")
    fun getSwipeCards(
        request: HttpServletRequest,
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "50") size: Int
    ): ResponseEntity<SwipeMatchFeedResponse> {
        val firebaseToken = request.getAttribute("firebaseUser") as? FirebaseToken
            ?: return ResponseEntity.status(401).build()
        
        val currentUserId = firebaseToken.uid
        val response = swipeMatchService.getSwipeFeed(currentUserId, page, size)
        
        return ResponseEntity.ok(response)
    }

    /**
     * POST endpoint to perform a swipe action on a profile
     * Actions: CONNECT (create PENDING room), ACCEPT (activate room), PASS/REJECT
     * Returns: { status, roomId } matching mobile SwipeActionResponse
     */
    @PostMapping("/action")
    fun performAction(
        request: HttpServletRequest,
        @RequestBody actionRequest: SwipeActionRequest
    ): ResponseEntity<SwipeActionResponse> {
        val firebaseToken = request.getAttribute("firebaseUser") as? FirebaseToken
            ?: return ResponseEntity.status(401).build()
        
        val currentUserId = firebaseToken.uid
        val result = swipeMatchService.performSwipeAction(currentUserId, actionRequest)
        
        return ResponseEntity.ok(result)
    }
}
