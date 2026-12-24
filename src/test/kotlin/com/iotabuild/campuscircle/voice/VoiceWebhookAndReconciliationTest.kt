package com.iotabuild.campuscircle.voice

import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.livekit.configuration.LiveKitProperties
import com.iotabuild.campuscircle.voice.livekit.configuration.VoiceProperties
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.participant.domain.VoiceRoomParticipantEntity
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.reconciliation.api.VoiceReconciliationController
import com.iotabuild.campuscircle.voice.reconciliation.application.VoiceReconciliationService
import com.iotabuild.campuscircle.voice.room.domain.VoiceRoomEntity
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import com.iotabuild.campuscircle.voice.webhook.application.InvalidWebhookSignatureException
import com.iotabuild.campuscircle.voice.webhook.application.LiveKitWebhookService
import com.iotabuild.campuscircle.voice.webhook.infrastructure.ProcessedLiveKitWebhookRepository
import livekit.LivekitModels
import livekit.LivekitWebhook
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyList
import org.mockito.Mockito.*
import org.springframework.http.HttpStatus
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

class VoiceWebhookAndReconciliationTest {

    private lateinit var processedRepo: ProcessedLiveKitWebhookRepository
    private lateinit var roomRepo: VoiceRoomRepository
    private lateinit var participantRepo: VoiceRoomParticipantRepository
    private lateinit var eventRepo: VoiceRoomEventRepository
    private lateinit var liveKitGateway: LiveKitGateway
    private lateinit var txTemplate: TransactionTemplate

    private val lkProps = LiveKitProperties(
        url = "https://lk.example.com",
        apiKey = "devkey",
        apiSecret = "secret_must_be_long_enough_for_hs256_signing_123456"
    )
    private val voiceProps = VoiceProperties(
        reconciliation = VoiceProperties.ReconciliationProperties(secret = "top-secret-reconcile")
    )

    private lateinit var webhookService: LiveKitWebhookService
    private lateinit var reconciliationService: VoiceReconciliationService

    @BeforeEach
    fun setUp() {
        processedRepo = mock(ProcessedLiveKitWebhookRepository::class.java)
        roomRepo = mock(VoiceRoomRepository::class.java)
        participantRepo = mock(VoiceRoomParticipantRepository::class.java)
        eventRepo = mock(VoiceRoomEventRepository::class.java)
        liveKitGateway = mock(LiveKitGateway::class.java)

        txTemplate = object : TransactionTemplate() {
            override fun <T> execute(action: TransactionCallback<T>): T? {
                return action.doInTransaction(SimpleTransactionStatus())
            }
        }

        webhookService = LiveKitWebhookService(
            lkProps, processedRepo, roomRepo, participantRepo, eventRepo, txTemplate
        )
        reconciliationService = VoiceReconciliationService(
            roomRepo, participantRepo, eventRepo, liveKitGateway,
            voiceProps, LiveKitProperties(), txTemplate
        )
    }

    @Test
    fun `webhook rejects missing or invalid signature`() {
        assertThrows<InvalidWebhookSignatureException> {
            webhookService.processRawWebhook("""{"event":"room_started"}""", null)
        }
        assertThrows<InvalidWebhookSignatureException> {
            webhookService.processRawWebhook("""{"event":"room_started"}""", "Bearer invalid.jwt.token")
        }
    }

    @Test
    fun `webhook verifies valid LiveKit signature and processes idempotently`() {
        val rawBody = """{"id":"evt_123","event":"participant_joined","room":{"name":"voice_r1"},"participant":{"identity":"user_1"}}"""
        val sha256B64 = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(rawBody.toByteArray(StandardCharsets.UTF_8))
        )
        val exp = Instant.now().plusSeconds(60).epochSecond
        val headerB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"HS256","typ":"JWT"}""".toByteArray(StandardCharsets.UTF_8))
        val payloadB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"iss":"${lkProps.apiKey}","sub":"${lkProps.apiKey}","exp":$exp,"sha256":"$sha256B64"}""".toByteArray(StandardCharsets.UTF_8))
        val signingInput = "$headerB64.$payloadB64"
        val mac = Mac.getInstance("HmacSHA256").apply {
            init(SecretKeySpec(lkProps.apiSecret.toByteArray(StandardCharsets.UTF_8), "HmacSHA256"))
        }
        val sigB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(mac.doFinal(signingInput.toByteArray(StandardCharsets.UTF_8)))
        val jwt = "$signingInput.$sigB64"

        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Room",
            createdBy = "host_1",
            livekitRoomName = "voice_r1",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        val participant = VoiceRoomParticipantEntity(
            id = UUID.randomUUID(),
            roomId = roomId,
            userId = "user_1",
            role = ParticipantRole.PARTICIPANT,
            status = ParticipantStatus.JOINING,
            livekitIdentity = "user_1"
        )

        `when`(processedRepo.existsById("evt_123")).thenReturn(false).thenReturn(true)
        `when`(roomRepo.findByLivekitRoomName("voice_r1")).thenReturn(room)
        `when`(
            participantRepo.findByRoomIdAndLivekitIdentityAndStatusIn(
                roomId,
                "user_1",
                listOf(ParticipantStatus.JOINING, ParticipantStatus.CONNECTED)
            )
        ).thenReturn(participant)

        assertTrue(webhookService.processRawWebhook(rawBody, "Bearer $jwt"))
        assertEquals(ParticipantStatus.CONNECTED, participant.status)

        // Second delivery of same event ID must be ignored idempotently
        assertFalse(webhookService.processRawWebhook(rawBody, "Bearer $jwt"))
    }

    @Test
    fun `out-of-order participant_left after room_finished is safely ignored`() {
        val roomId = UUID.randomUUID()
        val endedRoom = VoiceRoomEntity(
            id = roomId,
            title = "Ended",
            createdBy = "host_1",
            livekitRoomName = "voice_ended",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ENDED,
            endedAt = Instant.now()
        )
        `when`(processedRepo.existsById("evt_ooo")).thenReturn(false)
        `when`(roomRepo.findByLivekitRoomName("voice_ended")).thenReturn(endedRoom)

        val event = LivekitWebhook.WebhookEvent.newBuilder()
            .setId("evt_ooo")
            .setEvent("participant_left")
            .setRoom(LivekitModels.Room.newBuilder().setName("voice_ended").build())
            .setParticipant(LivekitModels.ParticipantInfo.newBuilder().setIdentity("user_1").build())
            .build()

        assertTrue(webhookService.processVerifiedEvent(event))
        verifyNoInteractions(participantRepo)
    }

    @Test
    fun `reconciliation expires reservations and ends rooms past host grace period`() {
        val now = Instant.now()
        val roomId = UUID.randomUUID()
        val expiredReservation = VoiceRoomParticipantEntity(
            id = UUID.randomUUID(),
            roomId = roomId,
            userId = "u1",
            role = ParticipantRole.PARTICIPANT,
            status = ParticipantStatus.JOINING,
            livekitIdentity = "u1",
            reservationExpiresAt = now.minusSeconds(10)
        )
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Grace Expired",
            createdBy = "host_1",
            livekitRoomName = "voice_grace",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE,
            hostDisconnectedAt = now.minusSeconds(90)
        )

        `when`(participantRepo.findExpiredReservations(now)).thenReturn(listOf(expiredReservation))
        `when`(roomRepo.findByStatusAndCreatedAtBefore(any(RoomStatus::class.java) ?: RoomStatus.CREATING, any(Instant::class.java) ?: now))
            .thenReturn(emptyList())
        `when`(roomRepo.findActiveRoomsWithExpiredHostGrace(any(Instant::class.java) ?: now))
            .thenReturn(listOf(room))
        `when`(roomRepo.findByIdForUpdate(roomId)).thenReturn(room)
        `when`(participantRepo.findAllByRoomIdAndStatusIn(eq(roomId) ?: roomId, anyList())).thenReturn(emptyList())

        val result = reconciliationService.reconcile(now)

        assertEquals(1, result.expiredReservationsCleaned)
        assertEquals(1, result.hostGraceExpiredRoomsEnded)
        assertEquals(ParticipantStatus.FAILED, expiredReservation.status)
        assertEquals(RoomStatus.ENDED, room.status)
        verify(liveKitGateway).deleteRoom("voice_grace")
    }

    @Test
    fun `reconciliation controller enforces secret header`() {
        val controller = VoiceReconciliationController(voiceProps, reconciliationService)

        assertEquals(HttpStatus.UNAUTHORIZED, controller.reconcile(null).statusCode)
        assertEquals(HttpStatus.FORBIDDEN, controller.reconcile("wrong").statusCode)

        `when`(participantRepo.findExpiredReservations(any(Instant::class.java) ?: Instant.now())).thenReturn(emptyList())
        `when`(roomRepo.findByStatusAndCreatedAtBefore(any(RoomStatus::class.java) ?: RoomStatus.CREATING, any(Instant::class.java) ?: Instant.now()))
            .thenReturn(emptyList())
        `when`(roomRepo.findActiveRoomsWithExpiredHostGrace(any(Instant::class.java) ?: Instant.now()))
            .thenReturn(emptyList())

        assertEquals(HttpStatus.OK, controller.reconcile("top-secret-reconcile").statusCode)
    }
}
