package com.iotabuild.campuscircle.CollabService.Repository

import com.iotabuild.campuscircle.CollabService.Models.RecruitmentRole
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface RecruitmentRoleRepository : JpaRepository<RecruitmentRole, UUID> {
    fun findAllByCollabIdAndIsActiveTrue(collabId: UUID): List<RecruitmentRole>
    fun findAllByCollabId(collabId: UUID): List<RecruitmentRole>
    fun findByIdAndCollabId(id: UUID, collabId: UUID): RecruitmentRole?
}
