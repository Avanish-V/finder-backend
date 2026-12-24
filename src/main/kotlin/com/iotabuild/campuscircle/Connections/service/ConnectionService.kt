package com.iotabuild.campuscircle.Connections.service

import com.iotabuild.campuscircle.ChatFeature.Service.ChatService
import com.iotabuild.campuscircle.Connections.models.dto.ConnectionRequestResponse
import com.iotabuild.campuscircle.Connections.models.dto.ConnectionResponse
import com.iotabuild.campuscircle.Connections.models.dto.ConnectionViewStatus
import com.iotabuild.campuscircle.Connections.models.entity.Connection
import com.iotabuild.campuscircle.Connections.models.entity.ConnectionRequest
import com.iotabuild.campuscircle.Connections.models.entity.RequestStatus
import com.iotabuild.campuscircle.Connections.repository.ConnectionRepository
import com.iotabuild.campuscircle.Connections.repository.ConnectionRequestRepository
import com.iotabuild.campuscircle.Notification.event.ConnectionAcceptedEvent
import com.iotabuild.campuscircle.Notification.event.ConnectionRequestEvent
import com.iotabuild.campuscircle.Notification.repository.NotificationRepository
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import org.springframework.context.ApplicationEventPublisher
import org.springframework.data.domain.Page
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import org.springframework.http.ResponseEntity
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.Instant
import java.util.UUID

@Service
class ConnectionService(
    private val userRepo: UserRepository,
    private val requestRepo: ConnectionRequestRepository,
    private val connectionRepo: ConnectionRepository,
    private val notificationRepo: NotificationRepository,
    private val chatService: ChatService,
    private val publisher: ApplicationEventPublisher
) {

    @Transactional
    fun sendRequest(senderUid: String, receiverUid: String, note: String? = null): ConnectionRequestResponse {
        if (senderUid == receiverUid) throw IllegalArgumentException("Cannot send request to yourself")

        val exist = connectionRepo.existsBetween(senderUid, receiverUid)
        if (exist != null) {
            throw IllegalStateException("User already connected")
        }

        val sender = userRepo.findById(senderUid).orElseThrow { IllegalStateException("Sender user not found") }
        val receiver = userRepo.findById(receiverUid).orElseThrow { IllegalStateException("Receiver user not found") }

        val existing = requestRepo.findBetweenUsers(senderUid, receiverUid)
        if (existing != null && existing.status == RequestStatus.PENDING) {
            throw IllegalStateException("A pending request already exists between users")
        }

        val trimmedNote = note?.trim()?.ifBlank { null }
        val request = ConnectionRequest(
            sender = sender,
            receiver = receiver,
            status = RequestStatus.PENDING,
            note = trimmedNote
        )
        val saved = requestRepo.save(request)

        val requestId = saved.id ?: UUID.randomUUID()
        publisher.publishEvent(ConnectionRequestEvent(receiverUid, senderUid, requestId, trimmedNote))

        return ConnectionRequestResponse(
            requestStatus = ConnectionViewStatus.REQUEST_SENT,
            id = saved.id?.toString(),
            note = saved.note
        )
    }

    @Transactional
    fun acceptRequest(requestId: UUID, actorUid: String, note: String? = null) {
        val req = requestRepo.findById(requestId).orElseThrow { IllegalArgumentException("Request not found") }

        if (req.receiver.uid != actorUid) throw IllegalStateException("Only receiver can accept")
        if (req.status != RequestStatus.PENDING) throw IllegalStateException("Request no longer pending")

        requestRepo.delete(req)
        notificationRepo.deleteByEntityId(requestId)

        val (a, b) = orderedPair(req.sender.uid, req.receiver.uid)
        if (connectionRepo.existsBetween(a, b) == null) {
            connectionRepo.save(Connection(userA = req.sender, userB = req.receiver, connectedAt = Instant.now()))
        }

        if (!note.isNullOrBlank()) {
            val roomId = chatService.fetchOrCreatePrivateRoom(actorUid, req.sender.uid)
            chatService.saveMessage(messageId = UUID.randomUUID(),roomId, actorUid, note.trim(), null)
        }

        publisher.publishEvent(ConnectionAcceptedEvent(req.sender.uid, actorUid, requestId))
    }

    @Transactional
    fun declineRequest(requestId: UUID, actorUid: String) {
        val req = requestRepo.findById(requestId).orElseThrow { IllegalArgumentException("Request not found") }

        if (req.receiver.uid != actorUid) throw IllegalStateException("Only receiver can decline")
        if (req.status != RequestStatus.PENDING) throw IllegalStateException("Request not pending")

        requestRepo.delete(req)
        notificationRepo.deleteByEntityId(requestId)
    }

    @Transactional
    fun cancelSentRequest(requestId: UUID, actorUid: String): ConnectionRequestResponse {
        val req = requestRepo.findById(requestId).orElseThrow { IllegalArgumentException("Request not found") }
        if (req.status != RequestStatus.PENDING) throw IllegalStateException("Only pending requests can be cancelled")

        requestRepo.delete(req)
        return ConnectionRequestResponse(requestStatus = ConnectionViewStatus.NOT_CONNECTED)
    }

    @Transactional
    fun deleteConnection(requestId: UUID, actorUid: String): ConnectionRequestResponse {
        val conn = connectionRepo.findById(requestId).orElseThrow { IllegalArgumentException("connection not found") }
        connectionRepo.delete(conn)
        return ConnectionRequestResponse(requestStatus = ConnectionViewStatus.NOT_CONNECTED)
    }

    fun getPendingRequestsForUser(receiverUid: String): List<ConnectionResponse> {
        return requestRepo.findPendingSenderDetailsByReceiverUid(receiverUid, RequestStatus.PENDING)
    }

    fun getConnectionStatus(viewerUid: String, profileUid: String): ConnectionRequestResponse {
        val conn = connectionRepo.existsBetween(viewerUid, profileUid)
        if (conn != null) {
            return ConnectionRequestResponse(
                requestStatus = ConnectionViewStatus.CONNECTED,
                id = conn.id?.toString()
            )
        }

        val req = requestRepo.findBetweenUsers(viewerUid, profileUid)
            ?: return ConnectionRequestResponse(requestStatus = ConnectionViewStatus.NOT_CONNECTED)

        return when {
            req.sender.uid == viewerUid -> ConnectionRequestResponse(
                requestStatus = ConnectionViewStatus.REQUEST_SENT,
                id = req.id?.toString(),
                note = req.note
            )
            else -> ConnectionRequestResponse(
                requestStatus = ConnectionViewStatus.REQUEST_RECEIVED,
                id = req.id?.toString(),
                note = req.note
            )
        }
    }

    fun listConnectionsForUser(userId: String, page: Int, size: Int): ResponseEntity<Page<ConnectionResponse>> {
        val pageable = PageRequest.of(page, size, Sort.by("connectedAt").descending())
        val result = connectionRepo.findAllForUser(userId, pageable)
        return ResponseEntity.ok(result)
    }

    private fun orderedPair(u1: String, u2: String): Pair<String, String> {
        return if (u1 < u2) Pair(u1, u2) else Pair(u2, u1)
    }
}
