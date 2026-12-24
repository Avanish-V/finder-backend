package com.iotabuild.campuscircle.AuraFeature.controller

import com.google.firebase.auth.FirebaseToken
import com.iotabuild.campuscircle.AuraFeature.dto.AppreciationCreditsResponse
import com.iotabuild.campuscircle.AuraFeature.dto.AppreciationRequest
import com.iotabuild.campuscircle.AuraFeature.dto.AppreciationResponse
import com.iotabuild.campuscircle.AuraFeature.dto.AuraSummaryResponse
import com.iotabuild.campuscircle.AuraFeature.Entity.AuraTransactionEntity
import com.iotabuild.campuscircle.AuraFeature.service.AppreciationService
import com.iotabuild.campuscircle.AuraFeature.service.AuraService
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.web.PageableDefault
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.*
import java.time.LocalDate

/**
 * REST controller for Aura system endpoints.
 * Provides check-in, summary, transaction history, and appreciation APIs.
 */
@RestController
@RequestMapping("/api/v1/aura")
class AuraController(
    private val auraService: AuraService,
    private val appreciationService: AppreciationService
) {

    /**
     * GET /api/v1/aura/me
     * Get comprehensive Aura summary for the authenticated user.
     */
    @GetMapping("/me")
    fun getAuraSummary(
        @AuthenticationPrincipal firebaseToken: FirebaseToken
    ): ResponseEntity<AuraSummaryResponse> {
        val summary = auraService.getAuraSummary(firebaseToken.uid)
        return ResponseEntity.ok(summary)
    }

    /**
     * POST /api/v1/aura/daily-checkin
     * Claim daily Aura check-in reward.
     * Returns updated summary including streak and milestone rewards.
     */
    @PostMapping("/daily-checkin")
    fun claimDailyAura(
        @AuthenticationPrincipal firebaseToken: FirebaseToken
    ): ResponseEntity<AuraSummaryResponse> {
        val response = auraService.claimDailyAura(firebaseToken.uid)
        return ResponseEntity.ok(response)
    }

    /**
     * GET /api/v1/aura/transactions
     * Get paginated transaction history for the authenticated user.
     */
    @GetMapping("/transactions")
    fun getTransactionHistory(
        @AuthenticationPrincipal firebaseToken: FirebaseToken,
        @PageableDefault(size = 20, sort = ["createdAt"]) pageable: Pageable
    ): ResponseEntity<Page<AuraTransactionEntity>> {
        val transactions = auraService.getTransactionHistory(firebaseToken.uid, pageable)
        return ResponseEntity.ok(transactions)
    }

    /**
     * POST /api/v1/aura/appreciations
     * Give appreciation to a post or comment.
     */
    @PostMapping("/appreciations")
    fun appreciate(
        @AuthenticationPrincipal firebaseToken: FirebaseToken,
        @RequestBody request: AppreciationRequest
    ): ResponseEntity<AppreciationResponse> {
        val response = appreciationService.appreciate(firebaseToken.uid, request)
        return ResponseEntity.ok(response)
    }

    /**
     * GET /api/v1/aura/appreciations/credits
     * Get remaining appreciation credits for the authenticated user.
     */
    @GetMapping("/appreciations/credits")
    fun getAppreciationCredits(
        @AuthenticationPrincipal firebaseToken: FirebaseToken
    ): ResponseEntity<AppreciationCreditsResponse> {
        val available = appreciationService.getAppreciationCredits(firebaseToken.uid)
        val today = LocalDate.now()
        val response = AppreciationCreditsResponse(
            available = available,
            total = 3,
            usedToday = 3 - available,
            resetsAt = today.plusDays(1).toString()
        )
        return ResponseEntity.ok(response)
    }

    /**
     * Exception handler for Aura-specific exceptions.
     */
    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(ex: IllegalArgumentException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.badRequest().body(ErrorResponse(ex.message ?: "Invalid request"))
    }

    @ExceptionHandler(IllegalStateException::class)
    fun handleIllegalState(ex: IllegalStateException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse(ex.message ?: "Operation not allowed"))
    }

    @ExceptionHandler(com.iotabuild.campuscircle.AuraFeature.service.NotFoundException::class)
    fun handleNotFound(ex: com.iotabuild.campuscircle.AuraFeature.service.NotFoundException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ErrorResponse(ex.message ?: "Resource not found"))
    }

    @ExceptionHandler(com.iotabuild.campuscircle.AuraFeature.service.InsufficientCreditsException::class)
    fun handleInsufficientCredits(ex: com.iotabuild.campuscircle.AuraFeature.service.InsufficientCreditsException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.status(HttpStatus.PAYMENT_REQUIRED).body(ErrorResponse(ex.message ?: "Insufficient credits"))
    }

    @ExceptionHandler(com.iotabuild.campuscircle.AuraFeature.service.DuplicateAppreciationException::class)
    fun handleDuplicateAppreciation(ex: com.iotabuild.campuscircle.AuraFeature.service.DuplicateAppreciationException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(ErrorResponse(ex.message ?: "Already appreciated"))
    }

    @ExceptionHandler(com.iotabuild.campuscircle.AuraFeature.service.SelfAppreciationException::class)
    fun handleSelfAppreciation(ex: com.iotabuild.campuscircle.AuraFeature.service.SelfAppreciationException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse(ex.message ?: "Cannot appreciate your own content"))
    }

    @ExceptionHandler(com.iotabuild.campuscircle.AuraFeature.service.UnauthorizedAppreciationException::class)
    fun handleUnauthorizedAppreciation(ex: com.iotabuild.campuscircle.AuraFeature.service.UnauthorizedAppreciationException): ResponseEntity<ErrorResponse> {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(ErrorResponse(ex.message ?: "Not authorized"))
    }
}

data class ErrorResponse(val message: String)

