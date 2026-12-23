package com.iotabuild.campuscircle.voice

import com.iotabuild.campuscircle.UserService.Models.Entity.UserEntity
import com.iotabuild.campuscircle.UserService.Repository.UserRepository
import com.iotabuild.campuscircle.voice.common.exception.VoiceRoomFullException
import com.iotabuild.campuscircle.voice.common.model.ParticipantRole
import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.model.RoomVisibility
import com.iotabuild.campuscircle.voice.livekit.client.LiveKitGateway
import com.iotabuild.campuscircle.voice.participant.application.VoiceParticipantService
import com.iotabuild.campuscircle.voice.participant.domain.VoiceRoomParticipantEntity
import com.iotabuild.campuscircle.voice.participant.infrastructure.VoiceRoomParticipantRepository
import com.iotabuild.campuscircle.voice.room.domain.VoiceRoomEntity
import com.iotabuild.campuscircle.voice.room.infrastructure.VoiceRoomRepository
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.mockito.ArgumentMatchers.anyBoolean
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.test.context.bean.override.mockito.MockitoBean
import java.time.Instant
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "VOICE_PG_TEST", matches = "true")
class VoiceCapacityConcurrencyPostgresTest {

    companion object {
        @JvmStatic
        @DynamicPropertySource
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("spring.datasource.url") {
                System.getenv("VOICE_PG_URL") ?: "jdbc:postgresql://localhost:55432/collabit_test"
            }
            registry.add("spring.datasource.username") { System.getenv("VOICE_PG_USER") ?: "postgres" }
            registry.add("spring.datasource.password") { System.getenv("VOICE_PG_PASSWORD") ?: "postgres" }
            registry.add("spring.flyway.enabled") { "true" }
            registry.add("spring.flyway.locations") { "classpath:db/migration" }
            registry.add("spring.jpa.hibernate.ddl-auto") { "validate" }
        }
    }

    @MockitoBean
    lateinit var liveKitGateway: LiveKitGateway

    @Autowired lateinit var userRepository: UserRepository
    @Autowired lateinit var roomRepository: VoiceRoomRepository
    @Autowired lateinit var participantRepository: VoiceRoomParticipantRepository
    @Autowired lateinit var participantService: VoiceParticipantService

    @Test
    fun `exactly one of two concurrent joiners reserves the 20th slot`() {
        `when`(liveKitGateway.generateParticipantToken(anyString(), anyString(), anyString(), anyLong(), anyBoolean()))
            .thenReturn("mock-jwt-token")

        val prefix = UUID.randomUUID().toString().take(8)
        val hostId = "host-$prefix"
        userRepository.save(UserEntity(uid = hostId, email = "$hostId@test.com", name = "Host"))

        val room = roomRepository.save(
            VoiceRoomEntity(
                title = "Concurrency Room",
                createdBy = hostId,
                livekitRoomName = "voice_conc_$prefix",
                visibility = RoomVisibility.PUBLIC,
                status = RoomStatus.ACTIVE,
                capacity = 20
            )
        )
        val roomId = room.id!!

        // Pre-populate 19 occupied slots (1 host + 18 participants)
        participantRepository.save(
            VoiceRoomParticipantEntity(
                roomId = roomId,
                userId = hostId,
                role = ParticipantRole.HOST,
                status = ParticipantStatus.CONNECTED,
                livekitIdentity = hostId,
                joinedAt = Instant.now()
            )
        )
        for (i in 1..18) {
            val uid = "p$i-$prefix"
            userRepository.save(UserEntity(uid = uid, email = "$uid@test.com", name = "User $i"))
            participantRepository.save(
                VoiceRoomParticipantEntity(
                    roomId = roomId,
                    userId = uid,
                    role = ParticipantRole.PARTICIPANT,
                    status = ParticipantStatus.CONNECTED,
                    livekitIdentity = uid,
                    joinedAt = Instant.now()
                )
            )
        }

        val contenderA = "contenderA-$prefix"
        val contenderB = "contenderB-$prefix"
        userRepository.save(UserEntity(uid = contenderA, email = "$contenderA@test.com", name = "Contender A"))
        userRepository.save(UserEntity(uid = contenderB, email = "$contenderB@test.com", name = "Contender B"))

        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)

        val futures = listOf(contenderA, contenderB).map { uid ->
            pool.submit(Callable {
                ready.countDown()
                start.await()
                runCatching { participantService.joinRoom(uid, roomId) }
            })
        }

        ready.await()
        start.countDown()

        val results = futures.map { it.get() }
        pool.shutdown()

        val successes = results.count { it.isSuccess }
        val fullFailures = results.count { it.exceptionOrNull() is VoiceRoomFullException }

        assertEquals(1, successes, "Exactly one contender must win the 20th slot")
        assertEquals(1, fullFailures, "Exactly one contender must be rejected with VoiceRoomFullException")
        assertEquals(20L, participantRepository.countOccupiedSlots(roomId, Instant.now()))
    }
}
