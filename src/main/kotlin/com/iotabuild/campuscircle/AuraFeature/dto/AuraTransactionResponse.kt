package com.iotabuild.campuscircle.AuraFeature.dto

import java.time.Instant
import java.util.UUID

data class AuraTransactionResponse(
    val id: UUID,
    val userId: String,
    val amount: Int,
    val type: AuraTransactionType,
    val sourceType: String?,
    val sourceId: String?,
    val description: String?,
    val createdAt: Instant
)