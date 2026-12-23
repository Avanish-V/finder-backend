package com.iotabuild.campuscircle.AuraFeature.repository

import com.iotabuild.campuscircle.AuraFeature.Entity.Appreciation
import com.iotabuild.campuscircle.AuraFeature.Entity.AppreciationTargetType
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface AppreciationRepository : JpaRepository<Appreciation, UUID> {
    
    fun existsBySenderIdAndTargetTypeAndTargetId(
        senderId: String,
        targetType: AppreciationTargetType,
        targetId: String
    ): Boolean
    
    fun findByReceiverIdOrderByCreatedAtDesc(receiverId: String, pageable: Pageable): Page<Appreciation>
    
    fun findBySenderIdOrderByCreatedAtDesc(senderId: String, pageable: Pageable): Page<Appreciation>
    
    @Query("SELECT COUNT(a) FROM Appreciation a WHERE a.senderId = :senderId AND a.createdAt >= CURRENT_DATE")
    fun countTodayAppreciationsBySender(senderId: String): Long
}
