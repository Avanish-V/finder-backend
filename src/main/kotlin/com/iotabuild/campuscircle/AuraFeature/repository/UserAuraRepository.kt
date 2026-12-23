package com.iotabuild.campuscircle.AuraFeature.repository

import com.iotabuild.campuscircle.AuraFeature.Entity.UserAura
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository

@Repository
interface UserAuraRepository : JpaRepository<UserAura, String>
