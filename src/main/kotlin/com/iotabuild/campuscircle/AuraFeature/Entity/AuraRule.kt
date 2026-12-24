package com.iotabuild.campuscircle.AuraFeature.Entity

import jakarta.persistence.*
import java.time.Instant
import java.util.UUID

/**
 * Configurable reward rules for different Aura activities.
 * Allows dynamic adjustment of points and limits without code changes.
 */
@Entity
@Table(
    name = "aura_rules",
    indexes = [
        Index(name = "idx_aura_rules_code", columnList = "code"),
        Index(name = "idx_aura_rules_enabled", columnList = "enabled")
    ]
)
data class AuraRule(
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    val id: UUID? = null,

    @Column(nullable = false, unique = true, length = 100)
    val code: String,

    @Column(nullable = false)
    val name: String,

    @Column(columnDefinition = "TEXT")
    val description: String? = null,

    @Column(nullable = false)
    val points: Int,

    @Column(name = "daily_limit")
    val dailyLimit: Int? = null,

    @Column(nullable = false)
    val enabled: Boolean = true,

    @Column(name = "created_at", nullable = false)
    val createdAt: Instant = Instant.now(),

    @Column(name = "updated_at", nullable = false)
    var updatedAt: Instant = Instant.now()
)
