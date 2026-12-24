package com.iotabuild.campuscircle.voice

import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.ReportCategory
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.common.model.StageStatus
import com.iotabuild.campuscircle.voice.common.model.TransportStatus
import com.iotabuild.campuscircle.voice.common.model.VoiceEventType
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomBanEntity
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomReportEntity
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomBanRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomEventRepository
import com.iotabuild.campuscircle.voice.moderation.infrastructure.VoiceRoomReportRepository
import com.iotabuild.campuscircle.voice.participant.domain.VoiceRoomParticipantEntity
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.domain.VoiceRoomEntity
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import com.iotabuild.campuscircle.voice.webhook.domain.ProcessedLiveKitWebhookEntity
import com.iotabuild.campuscircle.voice.webhook.infrastructure.ProcessedLiveKitWebhookRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import java.time.Instant
import java.util.UUID

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "VOICE_PG_TEST", matches = "true")
class VoiceSchemaPostgresIntegrationTest {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            val jdbcUrl = System.getenv("VOICE_PG_URL")
                ?: "jdbc:postgresql://localhost:55432/collabit_test"
            val user = System.getenv("VOICE_PG_USER") ?: "postgres"
            val pass = System.getenv("VOICE_PG_PASSWORD") ?: "postgres"

            registry.add("spring.datasource.url") { jdbcUrl }
            registry.add("spring.datasource.username") { user }
            registry.add("spring.datasource.password") { pass }
            registry.add("spring.flyway.enabled") { "true" }
            registry.add("spring.flyway.locations") { "classpath:db/migration" }
            registry.add("spring.jpa.hibernate.ddl-auto") { "validate" }
        }
    }

    @Autowired lateinit var userRepository: UserRepository
    @Autowired lateinit var roomRepository: VoiceRoomRepository
    @Autowired lateinit var participantRepository: VoiceRoomParticipantRepository
    @Autowired lateinit var banRepository: VoiceRoomBanRepository
    @Autowired lateinit var eventRepository: VoiceRoomEventRepository
    @Autowired lateinit var reportRepository: VoiceRoomReportRepository
    @Autowired lateinit var webhookRepository: ProcessedLiveKitWebhookRepository

    @Test
    fun `flyway migration and jpa schema validation pass with constraints enforced`() {
        val hostUid = "host-${UUID.randomUUID()}"
        val guestUid = "guest-${UUID.randomUUID()}"

        userRepository.save(UserEntity(uid = hostUid, email = "$hostUid@test.com", name = "Host"))
        userRepository.save(UserEntity(uid = guestUid, email = "$guestUid@test.com", name = "Guest"))

        val room = roomRepository.save(
            VoiceRoomEntity(
                title = "Backend Sync",
                description = "V1 Voice Room",
                createdBy = hostUid,
                livekitRoomName = "voice-${UUID.randomUUID()}",
                visibility = RoomVisibility.PUBLIC,
                status = RoomStatus.ACTIVE,
                capacity = 20
            )
        )
        val roomId = room.id!!

        val activeGuest = participantRepository.save(
            VoiceRoomParticipantEntity(
                roomId = roomId,
                userId = guestUid,
                role = ParticipantRole.PARTICIPANT,
                status = ParticipantStatus.JOINING,
                livekitIdentity = guestUid,
                reservationExpiresAt = Instant.now().plusSeconds(60)
            )
        )
        assertEquals(1L, participantRepository.countOccupiedSlots(roomId, Instant.now()))

        // Duplicate active membership for same user + room must fail partial unique index
        assertThrows(DataIntegrityViolationException::class.java) {
            participantRepository.saveAndFlush(
                VoiceRoomParticipantEntity(
                    roomId = roomId,
                    userId = guestUid,
                    role = ParticipantRole.PARTICIPANT,
                    status = ParticipantStatus.CONNECTED,
                    livekitIdentity = "$guestUid-2"
                )
            )
        }

        // After leaving, user can rejoin cleanly
        activeGuest.status = ParticipantStatus.LEFT
        activeGuest.leftAt = Instant.now()
        participantRepository.saveAndFlush(activeGuest)

        participantRepository.saveAndFlush(
            VoiceRoomParticipantEntity(
                roomId = roomId,
                userId = guestUid,
                role = ParticipantRole.PARTICIPANT,
                status = ParticipantStatus.CONNECTED,
                livekitIdentity = guestUid,
                joinedAt = Instant.now()
            )
        )

        // Ban uniqueness
        banRepository.saveAndFlush(
            VoiceRoomBanEntity(
                roomId = roomId,
                bannedUserId = guestUid,
                moderatorId = hostUid,
                reason = "Disruptive"
            )
        )
        assertTrue(banRepository.isUserBanned(roomId, guestUid, Instant.now()))

        // JSONB event
        eventRepository.saveAndFlush(
            VoiceRoomEventEntity(
                roomId = roomId,
                actorId = hostUid,
                targetId = guestUid,
                eventType = VoiceEventType.PARTICIPANT_BANNED,
                metadata = mapOf("reason" to "Disruptive")
            )
        )

        // Discovery queries (null search & non-null search) must execute cleanly on PostgreSQL
        val allPublic = roomRepository.findByVisibilityAndStatusAndIsDeletedFalseOrderByCreatedAtDesc(
            RoomVisibility.PUBLIC,
            RoomStatus.ACTIVE,
            org.springframework.data.domain.PageRequest.of(0, 20)
        )
        assertTrue(allPublic.content.any { it.id == roomId })

        val filtered = roomRepository.findByVisibilityAndStatusAndIsDeletedFalseAndTitleContainingIgnoreCaseOrderByCreatedAtDesc(
            RoomVisibility.PUBLIC,
            RoomStatus.ACTIVE,
            "backend",
            org.springframework.data.domain.PageRequest.of(0, 20)
        )
        assertTrue(filtered.content.any { it.id == roomId })

        // Report persistence
        val report = reportRepository.saveAndFlush(
            VoiceRoomReportEntity(
                roomId = roomId,
                reporterId = hostUid,
                reportedUserId = guestUid,
                category = ReportCategory.HARASSMENT,
                description = "Disruptive audio"
            )
        )
        assertNotNull(report.id)

        // Soft delete hides room from active discovery while preserving room & participant history
        room.isDeleted = true
        room.deletedAt = Instant.now()
        room.deletedBy = hostUid
        roomRepository.saveAndFlush(room)
        assertNull(roomRepository.findByIdAndIsDeletedFalse(roomId))
        assertTrue(roomRepository.findById(roomId).isPresent)
        assertTrue(participantRepository.findAllByRoomIdAndStatusIn(roomId, listOf(ParticipantStatus.CONNECTED)).isNotEmpty())

        // Webhook idempotency PK
        val eventId = "evt-${UUID.randomUUID()}"
        webhookRepository.saveAndFlush(
            ProcessedLiveKitWebhookEntity(eventId = eventId, eventType = "participant_joined")
        )
        assertTrue(webhookRepository.existsById(eventId))
    }
}
