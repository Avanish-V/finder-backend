package com.iotabuild.campuscircle.ChatFeature.Repository

import com.iotabuild.campuscircle.ChatFeature.Models.ChatMessageEntity
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

interface MessageSenderProjection {
    val id: UUID
    val senderUid: String
}

interface ChatMessageRepository : JpaRepository<ChatMessageEntity, UUID> {
    fun findByRoomIdOrderByCreatedAtDesc(roomId: UUID, pageable: Pageable): List<ChatMessageEntity>
    fun findFirstByRoomIdOrderByCreatedAtDesc(roomId: UUID): ChatMessageEntity?
    fun countByRoomIdAndSenderUidNotAndIsReadFalse(roomId: UUID, senderUid: String): Int

    @Query("SELECT m.id AS id, m.sender.uid AS senderUid FROM ChatMessageEntity m WHERE m.room.id = :roomId AND m.sender.uid != :userId AND m.isRead = false")
    fun findUnreadMessageInfo(roomId: UUID, userId: String): List<MessageSenderProjection>

    @Query("SELECT m.id AS id, m.sender.uid AS senderUid FROM ChatMessageEntity m WHERE m.room.id = :roomId AND m.sender.uid != :userId AND m.isRead = false AND m.id IN :messageIds")
    fun findUnreadMessageInfoByIds(roomId: UUID, userId: String, messageIds: List<UUID>): List<MessageSenderProjection>

    @Modifying(clearAutomatically = true)
    @Query("UPDATE ChatMessageEntity m SET m.isRead = true WHERE m.id IN :ids")
    fun markMessagesAsReadByIds(ids: List<UUID>): Int

    @Modifying
    @Transactional
    @Query("UPDATE ChatMessageEntity m SET m.isRead = true WHERE m.room.id = :roomId AND m.sender.uid != :userId AND m.isRead = false")
    fun markMessagesAsRead(roomId: UUID, userId: String): Int
}
