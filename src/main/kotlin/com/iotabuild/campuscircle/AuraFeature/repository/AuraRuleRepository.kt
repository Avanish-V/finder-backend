package com.iotabuild.campuscircle.AuraFeature.repository

import com.iotabuild.campuscircle.AuraFeature.Entity.AuraRule
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface AuraRuleRepository : JpaRepository<AuraRule, UUID> {
    
    fun findByCode(code: String): AuraRule?
    
    fun findByEnabledTrue(): List<AuraRule>
}
