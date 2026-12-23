package com.iotabuild.campuscircle.CollabService.Repository

import com.iotabuild.campuscircle.CollabService.Models.CollabConnectRequest
import com.iotabuild.campuscircle.CollabService.Models.CollabRequestStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
interface CollabConnectRequestRepository : JpaRepository<CollabConnectRequest, UUID> {
    fun findAllByCollabIdAndStatusIn(collabId: UUID, statusList: List<CollabRequestStatus>): List<CollabConnectRequest>
    fun findByCollabIdAndSenderUid(collabId: UUID, senderUid: String): CollabConnectRequest?
    fun findByCollabIdAndSenderUidAndRoleId(collabId: UUID, senderUid: String, roleId: String): CollabConnectRequest?
    fun findAllBySenderUidAndStatus(senderUid: String, status: CollabRequestStatus): List<CollabConnectRequest>
    fun findAllByCollabIdInAndStatus(collabIds: Collection<UUID>, status: CollabRequestStatus): List<CollabConnectRequest>
}
