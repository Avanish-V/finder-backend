package com.iotabuild.campuscircle.voice

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.voice.common.exception.LiveKitUnavailableException
import com.iotabuild.campuscircle.voice.common.exception.VoiceHostCannotRaiseHandException
import com.iotabuild.campuscircle.voice.common.exception.VoiceHostPermissionRequiredException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidParticipantIdException
import com.iotabuild.campuscircle.voice.common.exception.VoiceInvalidStateException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantBannedException
import com.iotabuild.campuscircle.voice.common.exception.VoiceParticipantNotWaitingException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomFullException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotActiveException
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomNotFoundException
import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.ReportCategory
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.common.model.StageStatus
import com.iotabuild.campuscircle.voice.livekit.adapter.LiveKitGatewayAdapter
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.livekit.configuration.LiveKitProperties
import com.iotabuild.campuscircle.voice.livekit.configuration.VoiceProperties
import com.iotabuild.campuscircle.voice.moderation.application.VoiceModerationService
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomReportEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomBanRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomReportRepository
import com.iotabuild.campuscircle.voice.participant.application.VoiceParticipantService
import com.iotabuild.campuscircle.voice.participant.domain.VoiceRoomParticipantEntity
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.application.VoiceRoomService
import com.iotabuild.campuscircle.voice.room.domain.VoiceRoomEntity
import com.iotabuild.campuscircle.voice.room.dto.BanParticipantRequest
import com.iotabuild.campuscircle.voice.room.dto.CreateVoiceRoomRequest
import com.iotabuild.campuscircle.voice.room.dto.ReportParticipantRequest
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyInt
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.*
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionCallback
import org.springframework.transaction.support.TransactionTemplate
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.util.Base64
import java.util.Optional
import java.util.UUID

class VoiceServiceUnitTest {

    private lateinit var roomRepository: VoiceRoomRepository
    private lateinit var participantRepository: VoiceRoomParticipantRepository
    private lateinit var banRepository: VoiceRoomBanRepository
    private lateinit var eventRepository: VoiceRoomEventRepository
    private lateinit var reportRepository: VoiceRoomReportRepository
    private lateinit var userRepository: UserRepository
    private lateinit var liveKitGateway: LiveKitGateway
    private lateinit var txTemplate: TransactionTemplate

    private val voiceProperties = VoiceProperties()
    private val liveKitProperties = LiveKitProperties(
        url = "https://lk.example.com",
        apiKey = "devkey",
        apiSecret = "secret_must_be_long_enough_for_hs256_signing_123456"
    )

    private lateinit var roomService: VoiceRoomService
    private lateinit var participantService: VoiceParticipantService
    private lateinit var moderationService: VoiceModerationService

    @BeforeEach
    fun setUp() {
        roomRepository = mock(VoiceRoomRepository::class.java)
        participantRepository = mock(VoiceRoomParticipantRepository::class.java)
        banRepository = mock(VoiceRoomBanRepository::class.java)
        eventRepository = mock(VoiceRoomEventRepository::class.java)
        reportRepository = mock(VoiceRoomReportRepository::class.java)
        userRepository = mock(UserRepository::class.java)
        liveKitGateway = mock(LiveKitGateway::class.java)

        txTemplate = object : TransactionTemplate() {
            override fun <T> execute(action: TransactionCallback<T>): T? {
                return action.doInTransaction(SimpleTransactionStatus())
            }
        }

        `when`(roomRepository.save(any(VoiceRoomEntity::class.java))).thenAnswer { inv ->
            val e = inv.getArgument<VoiceRoomEntity>(0)
            if (e.id == null) {
                VoiceRoomEntity(
                    id = UUID.randomUUID(),
                    title = e.title,
                    description = e.description,
                    createdBy = e.createdBy,
                    livekitRoomName = e.livekitRoomName,
                    visibility = e.visibility,
                    status = e.status,
                    capacity = e.capacity,
                    hostDisconnectedAt = e.hostDisconnectedAt,
                    createdAt = e.createdAt,
                    updatedAt = e.updatedAt,
                    endedAt = e.endedAt
                )
            } else e
        }

        roomService = VoiceRoomService(
            roomRepository, participantRepository, eventRepository,
            userRepository, liveKitGateway, voiceProperties, txTemplate
        )
        participantService = VoiceParticipantService(
            roomRepository, participantRepository, banRepository, eventRepository,
            userRepository, liveKitGateway, voiceProperties, liveKitProperties, txTemplate
        )
        moderationService = VoiceModerationService(
            roomRepository, participantRepository, banRepository, eventRepository,
            reportRepository, liveKitGateway, txTemplate
        )
    }

    private fun <T> eqNonNull(value: T): T {
        eq(value)
        return value
    }

    private fun anyInstant(): Instant {
        any(Instant::class.java)
        return Instant.EPOCH
    }

    @Test
    fun `createRoom marks room FAILED if LiveKit createRoom fails`() {
        val hostId = "host-1"
        `when`(userRepository.existsById(hostId)).thenReturn(true)
        doThrow(LiveKitUnavailableException("down"))
            .`when`(liveKitGateway).createRoom(anyString(), anyInt())

        val roomId = UUID.randomUUID()
        val creatingEntity = VoiceRoomEntity(
            id = roomId,
            title = "Test",
            createdBy = hostId,
            livekitRoomName = "voice_1",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.CREATING
        )
        `when`(roomRepository.save(any(VoiceRoomEntity::class.java))).thenReturn(creatingEntity)
        `when`(roomRepository.findById(roomId)).thenReturn(Optional.of(creatingEntity))

        assertThrows<LiveKitUnavailableException> {
            roomService.createRoom(hostId, CreateVoiceRoomRequest("Test"))
        }
        assertEquals(RoomStatus.FAILED, creatingEntity.status)
    }

    @Test
    fun `non-host joins in WAITING stage with isolated LiveKit token`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Stage Room",
            createdBy = "host-1",
            livekitRoomName = "voice_stage",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE,
            capacity = 20
        )
        `when`(roomRepository.findByIdForUpdate(roomId)).thenReturn(room)
        `when`(banRepository.isUserBanned(eqNonNull(roomId), eqNonNull("guest-1"), anyInstant())).thenReturn(false)
        `when`(userRepository.findById("guest-1")).thenReturn(Optional.of(UserEntity(uid = "guest-1", name = "Guest")))
        `when`(participantRepository.findActiveByRoomIdAndUserId(roomId, "guest-1")).thenReturn(null)
        `when`(participantRepository.countOccupiedSlots(eqNonNull(roomId), anyInstant())).thenReturn(1L)
        `when`(participantRepository.save(any(VoiceRoomParticipantEntity::class.java))).thenAnswer { inv ->
            val p = inv.getArgument<VoiceRoomParticipantEntity>(0)
            VoiceRoomParticipantEntity(
                id = UUID.randomUUID(),
                roomId = p.roomId,
                userId = p.userId,
                role = p.role,
                status = p.status,
                stageStatus = p.stageStatus,
                transportStatus = p.transportStatus,
                isMuted = p.isMuted,
                handRaised = p.handRaised,
                livekitIdentity = p.livekitIdentity
            )
        }
        `when`(liveKitGateway.generateParticipantToken(anyString(), anyString(), anyString(), anyLong(), anyBoolean()))
            .thenReturn("waiting-jwt")

        val response = participantService.joinRoom("guest-1", roomId)
        assertEquals(StageStatus.WAITING, response.stageStatus)
        assertEquals(ParticipantRole.PARTICIPANT, response.role)
        verify(liveKitGateway).generateParticipantToken(
            roomName = "voice_stage",
            identity = "guest-1",
            displayName = "Guest",
            ttlSeconds = 1800,
            canPublishAndSubscribe = false
        )
        verify(liveKitGateway).sendRoomData(
            "voice_stage",
            """{"type":"ROOM_PARTICIPANT_WAITING","roomId":"$roomId","userId":"guest-1","stageStatus":"WAITING"}"""
        )
    }

    @Test
    fun `approveToStage validates blank id, non-host, non-active room, already on stage, and full room`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Stage Room",
            createdBy = "host-1",
            livekitRoomName = "voice_stage",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE,
            capacity = 20
        )
        val waitingParticipant = VoiceRoomParticipantEntity(
            id = UUID.randomUUID(),
            roomId = roomId,
            userId = "guest-1",
            role = ParticipantRole.PARTICIPANT,
            status = ParticipantStatus.CONNECTED,
            stageStatus = StageStatus.WAITING,
            livekitIdentity = "guest-1"
        )

        assertThrows<VoiceInvalidParticipantIdException> {
            moderationService.approveToStage("host-1", roomId, "   ")
        }

        `when`(roomRepository.findByIdForUpdate(roomId)).thenReturn(room)
        assertThrows<VoiceHostPermissionRequiredException> {
            moderationService.approveToStage("guest-2", roomId, "guest-1")
        }

        room.status = RoomStatus.CREATING
        assertThrows<VoiceRoomNotActiveException> {
            moderationService.approveToStage("host-1", roomId, "guest-1")
        }

        room.status = RoomStatus.ACTIVE
        waitingParticipant.stageStatus = StageStatus.ON_STAGE
        `when`(participantRepository.findActiveByRoomIdAndUserId(roomId, "guest-1")).thenReturn(waitingParticipant)
        assertThrows<VoiceParticipantNotWaitingException> {
            moderationService.approveToStage("host-1", roomId, "guest-1")
        }

        waitingParticipant.stageStatus = StageStatus.WAITING
        `when`(participantRepository.countOccupiedSlots(eqNonNull(roomId), anyInstant())).thenReturn(21L)
        assertThrows<VoiceRoomFullException> {
            moderationService.approveToStage("host-1", roomId, "guest-1")
        }
    }

    @Test
    fun `ordinary participant can raise and lower hand while host is rejected`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Stage Room",
            createdBy = "host-1",
            livekitRoomName = "voice_stage",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        val guest = VoiceRoomParticipantEntity(
            id = UUID.randomUUID(),
            roomId = roomId,
            userId = "guest-1",
            role = ParticipantRole.PARTICIPANT,
            status = ParticipantStatus.CONNECTED,
            stageStatus = StageStatus.WAITING,
            handRaised = false,
            livekitIdentity = "guest-1"
        )
        `when`(roomRepository.findByIdAndIsDeletedFalse(roomId)).thenReturn(room)
        `when`(participantRepository.findActiveByRoomIdAndUserId(roomId, "guest-1")).thenReturn(guest)

        assertThrows<VoiceHostCannotRaiseHandException> {
            participantService.setHandRaised("host-1", roomId, true)
        }
        assertThrows<VoiceHostCannotRaiseHandException> {
            participantService.setHandRaised("host-1", roomId, false)
        }

        participantService.setHandRaised("guest-1", roomId, true)
        assertTrue(guest.handRaised)
        verify(liveKitGateway).sendRoomData(
            "voice_stage",
            """{"type":"PARTICIPANT_HAND_RAISED","roomId":"$roomId","userId":"guest-1","handRaised":true}"""
        )

        participantService.setHandRaised("guest-1", roomId, false)
        assertFalse(guest.handRaised)
        verify(liveKitGateway).sendRoomData(
            "voice_stage",
            """{"type":"PARTICIPANT_HAND_LOWERED","roomId":"$roomId","userId":"guest-1","handRaised":false}"""
        )
    }

    @Test
    fun `host approveToStage and moveToWaiting toggle LiveKit permissions`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Stage Room",
            createdBy = "host-1",
            livekitRoomName = "voice_stage",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        val participant = VoiceRoomParticipantEntity(
            id = UUID.randomUUID(),
            roomId = roomId,
            userId = "guest-1",
            role = ParticipantRole.PARTICIPANT,
            status = ParticipantStatus.CONNECTED,
            stageStatus = StageStatus.WAITING,
            livekitIdentity = "guest-1"
        )
        `when`(roomRepository.findByIdForUpdate(roomId)).thenReturn(room)
        `when`(participantRepository.findActiveByRoomIdAndUserId(roomId, "guest-1")).thenReturn(participant)

        moderationService.approveToStage("host-1", roomId, "guest-1")
        assertEquals(StageStatus.ON_STAGE, participant.stageStatus)
        verify(liveKitGateway).updateParticipantStagePermissions("voice_stage", "guest-1", onStage = true)

        moderationService.moveToWaiting("host-1", roomId, "guest-1")
        assertEquals(StageStatus.WAITING, participant.stageStatus)
        assertTrue(participant.isMuted)
        verify(liveKitGateway).updateParticipantStagePermissions("voice_stage", "guest-1", onStage = false)
    }

    @Test
    fun `softDeleteRoom marks isDeleted true and prevents future joins`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "To Delete",
            createdBy = "host-1",
            livekitRoomName = "voice_del",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        `when`(roomRepository.findByIdForUpdate(roomId)).thenReturn(room)
        `when`(participantRepository.findAllByRoomIdAndStatusIn(eqNonNull(roomId), anyList())).thenReturn(emptyList())

        roomService.softDeleteRoom("host-1", roomId)

        assertTrue(room.isDeleted)
        assertNotNull(room.deletedAt)
        assertEquals("host-1", room.deletedBy)
        assertEquals(RoomStatus.ENDED, room.status)
        verify(roomRepository, never()).delete(any())

        assertThrows<VoiceRoomNotFoundException> {
            participantService.joinRoom("guest-1", roomId)
        }
    }

    @Test
    fun `reportParticipant validates self-report and saves report`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Room",
            createdBy = "host-1",
            livekitRoomName = "voice_rep",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        `when`(roomRepository.findByIdAndIsDeletedFalse(roomId)).thenReturn(room)
        `when`(reportRepository.countByReporterIdAndCreatedAtAfter(eqNonNull("host-1"), anyInstant())).thenReturn(0L)

        assertThrows<VoiceInvalidStateException> {
            moderationService.reportParticipant("host-1", roomId, ReportParticipantRequest("host-1", ReportCategory.SPAM))
        }

        moderationService.reportParticipant(
            "host-1",
            roomId,
            ReportParticipantRequest("guest-1", ReportCategory.HARASSMENT, "Abusive")
        )
        verify(reportRepository).save(any(VoiceRoomReportEntity::class.java))
    }

    @Test
    fun `joinRoom rejects banned user`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Open",
            createdBy = "host-1",
            livekitRoomName = "voice_open",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        `when`(roomRepository.findByIdForUpdate(roomId)).thenReturn(room)
        `when`(banRepository.isUserBanned(eqNonNull(roomId), eqNonNull("banned-user"), anyInstant())).thenReturn(true)

        assertThrows<VoiceParticipantBannedException> {
            participantService.joinRoom("banned-user", roomId)
        }
    }

    @Test
    fun `moderation rejects non-host and prevents moderating host`() {
        val roomId = UUID.randomUUID()
        val room = VoiceRoomEntity(
            id = roomId,
            title = "Open",
            createdBy = "host-1",
            livekitRoomName = "voice_mod",
            visibility = RoomVisibility.PUBLIC,
            status = RoomStatus.ACTIVE
        )
        `when`(roomRepository.findByIdForUpdate(roomId)).thenReturn(room)

        assertThrows<VoiceHostPermissionRequiredException> {
            moderationService.kickParticipant("not-host", roomId, "guest-1")
        }

        assertThrows<VoiceInvalidStateException> {
            moderationService.banParticipant("host-1", roomId, "host-1", BanParticipantRequest())
        }
    }

    @Test
    fun `livekit adapter generates isolated waiting token and on-stage audio token`() {
        val adapter = LiveKitGatewayAdapter(liveKitProperties)
        val stageJwt = adapter.generateParticipantToken(
            roomName = "voice_room_1",
            identity = "user_123",
            displayName = "Alice",
            ttlSeconds = 1800,
            canPublishAndSubscribe = true
        )
        val waitingJwt = adapter.generateParticipantToken(
            roomName = "voice_room_1",
            identity = "user_456",
            displayName = "Bob",
            ttlSeconds = 1800,
            canPublishAndSubscribe = false
        )

        val mapper = ObjectMapper()
        val stageClaims = mapper.readTree(String(Base64.getUrlDecoder().decode(stageJwt.split(".")[1]), StandardCharsets.UTF_8))
        val stageVideo = stageClaims["video"]
        assertTrue(stageVideo["roomJoin"].asBoolean())
        assertTrue(stageVideo["canPublish"].asBoolean())
        assertTrue(stageVideo["canSubscribe"].asBoolean())
        assertEquals(listOf("microphone"), stageVideo["canPublishSources"].map { it.asText() })

        val waitClaims = mapper.readTree(String(Base64.getUrlDecoder().decode(waitingJwt.split(".")[1]), StandardCharsets.UTF_8))
        val waitVideo = waitClaims["video"]
        assertTrue(waitVideo["roomJoin"].asBoolean())
        assertFalse(waitVideo["canPublish"]?.asBoolean() ?: false)
        assertFalse(waitVideo["canSubscribe"]?.asBoolean() ?: false)
    }
}
