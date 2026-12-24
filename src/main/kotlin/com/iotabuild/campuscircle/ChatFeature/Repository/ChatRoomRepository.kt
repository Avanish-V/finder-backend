package com.iotabuild.campuscircle.ChatFeature.Repository

import com.iotabuild.campuscircle.ChatFeature.Models.ChatRoomEntity
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface ChatRoomRepository : JpaRepository<ChatRoomEntity, UUID> {
    
    /**
     * Finds a chat room between two users regardless of order
     */
    @Query("""
        SELECT DISTINCT r FROM ChatRoomEntity r 
        JOIN ChatParticipantEntity p1 ON p1.room.id = r.id 
        JOIN ChatParticipantEntity p2 ON p2.room.id = r.id 
        WHERE p1.user.uid = :userAId AND p2.user.uid = :userBId
    """)
    fun findRoomBetweenUsers(
        @Param("userAId") userAId: String, 
        @Param("userBId") userBId: String
    ): ChatRoomEntity?
}
