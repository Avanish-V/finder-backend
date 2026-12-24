package com.iotabuild.campuscircle.AuraFeature.repository

import com.iotabuild.campuscircle.AuraFeature.Entity.AuraTransactionEntity
import com.iotabuild.campuscircle.AuraFeature.dto.AuraTransactionType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface AuraTransactionRepository : JpaRepository<AuraTransactionEntity, UUID> {
    
    fun findByIdempotencyKey(idempotencyKey: String): AuraTransactionEntity?
    
    fun findByUserIdOrderByCreatedAtDesc(userId: String, pageable: Pageable): Page<AuraTransactionEntity>
    
    @Query("SELECT COUNT(t) FROM AuraTransactionEntity t WHERE t.userId = :userId AND t.type = :type AND t.createdAt >= CURRENT_DATE")
    fun countTodayTransactionsByUserAndType(userId: String, type: AuraTransactionType): Long
    
    // Legacy support
    @Deprecated("Use findByIdempotencyKey instead")
    fun findByUserIdAndTypeAndSourceId(
        userId: String,
        type: AuraTransactionType,
        sourceId: String
    ): AuraTransactionEntity?
}

