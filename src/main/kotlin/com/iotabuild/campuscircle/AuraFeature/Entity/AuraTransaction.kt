package com.iotabuild.campuscircle.AuraFeature.Entity

import com.iotabuild.campuscircle.AuraFeature.dto.AuraTransactionType
import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

/**
 * Immutable ledger entry for every Aura point change.
 * Provides complete audit trail of all rewards and adjustments.
 */
@Entity
@Table(
    name = "aura_transactions",
    indexes = [
        Index(name = "idx_aura_transactions_user_id", columnList = "user_id"),
        Index(name = "idx_aura_transactions_rule_code", columnList = "rule_code"),
        Index(name = "idx_aura_transactions_created_at", columnList = "created_at"),
        Index(name = "idx_aura_transactions_user_created", columnList = "user_id,created_at"),
        Index(name = "idx_aura_transactions_idempotency", columnList = "idempotency_key")
    ]
)
data class AuraTransactionEntity(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(name = "user_id", nullable = false)
    val userId: String,

    @Column(nullable = false)
    val amount: Int,

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_code", nullable = false)
    val type: AuraTransactionType,

    @Column(name = "source_type", length = 50)
    val sourceType: String? = null,

    @Column(name = "source_id")
    val sourceId: String? = null,

    @Column(columnDefinition = "TEXT")
    val description: String? = null,

    @Column(name = "idempotency_key", length = 500)
    val idempotencyKey: String? = null,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now()
)
