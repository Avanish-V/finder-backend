package com.iotabuild.campuscircle.voice

import com.iotabuild.campuscircle.voice.common.model.ParticipantStatus
import com.iotabuild.campuscircle.voice.common.model.RoomStatus
import com.iotabuild.campuscircle.voice.common.validation.VoiceValidation
import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomBanEntity
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.time.Instant
import java.util.UUID

class VoiceDomainValidationTest {

    @Test
    fun `title validation trims and enforces bounds`() {
        assertEquals("Study Jam", VoiceValidation.normalizeAndValidateTitle("  Study Jam  "))
        assertThrows<IllegalArgumentException> { VoiceValidation.normalizeAndValidateTitle("ab") }
        assertThrows<IllegalArgumentException> { VoiceValidation.normalizeAndValidateTitle("   ") }
        assertThrows<IllegalArgumentException> { VoiceValidation.normalizeAndValidateTitle("a".repeat(121)) }
    }

    @Test
    fun `description validation normalizes blank to null and enforces max length`() {
        assertNull(VoiceValidation.normalizeAndValidateDescription(null))
        assertNull(VoiceValidation.normalizeAndValidateDescription("   "))
        assertEquals("Deep work", VoiceValidation.normalizeAndValidateDescription(" Deep work "))
        assertThrows<IllegalArgumentException> {
            VoiceValidation.normalizeAndValidateDescription("x".repeat(501))
        }
    }

    @Test
    fun `capacity validation enforces 2 to 20 range`() {
        VoiceValidation.validateCapacity(2)
        VoiceValidation.validateCapacity(20)
        assertThrows<IllegalArgumentException> { VoiceValidation.validateCapacity(1) }
        assertThrows<IllegalArgumentException> { VoiceValidation.validateCapacity(21) }
    }

    @Test
    fun `room lifecycle transitions enforce valid state machine`() {
        assertTrue(RoomStatus.CREATING.canTransitionTo(RoomStatus.ACTIVE))
        assertTrue(RoomStatus.CREATING.canTransitionTo(RoomStatus.FAILED))
        assertTrue(RoomStatus.CREATING.canTransitionTo(RoomStatus.ENDED))
        assertTrue(RoomStatus.ACTIVE.canTransitionTo(RoomStatus.ENDING))
        assertTrue(RoomStatus.ACTIVE.canTransitionTo(RoomStatus.ENDED))
        assertTrue(RoomStatus.ACTIVE.canTransitionTo(RoomStatus.FAILED))
        assertTrue(RoomStatus.ENDING.canTransitionTo(RoomStatus.ENDED))
        assertTrue(RoomStatus.ENDING.canTransitionTo(RoomStatus.FAILED))

        assertFalse(RoomStatus.ACTIVE.canTransitionTo(RoomStatus.CREATING))
        assertFalse(RoomStatus.ENDED.canTransitionTo(RoomStatus.ACTIVE))
        assertFalse(RoomStatus.FAILED.canTransitionTo(RoomStatus.ACTIVE))
        assertTrue(RoomStatus.ENDED.isTerminal())
        assertTrue(RoomStatus.FAILED.isTerminal())
    }

    @Test
    fun `participant slot occupancy only counts JOINING and CONNECTED`() {
        assertTrue(ParticipantStatus.JOINING.isOccupyingSlot())
        assertTrue(ParticipantStatus.CONNECTED.isOccupyingSlot())
        assertFalse(ParticipantStatus.LEFT.isOccupyingSlot())
        assertFalse(ParticipantStatus.KICKED.isOccupyingSlot())
        assertFalse(ParticipantStatus.BANNED.isOccupyingSlot())
        assertFalse(ParticipantStatus.FAILED.isOccupyingSlot())
    }

    @Test
    fun `ban entity checks expiry correctly`() {
        val permanent = VoiceRoomBanEntity(
            roomId = UUID.randomUUID(),
            bannedUserId = "u1",
            moderatorId = "host1",
            expiresAt = null
        )
        assertTrue(permanent.isActiveAt(Instant.now()))

        val expired = VoiceRoomBanEntity(
            roomId = UUID.randomUUID(),
            bannedUserId = "u2",
            moderatorId = "host1",
            expiresAt = Instant.now().minusSeconds(60)
        )
        assertFalse(expired.isActiveAt(Instant.now()))

        val active = VoiceRoomBanEntity(
            roomId = UUID.randomUUID(),
            bannedUserId = "u3",
            moderatorId = "host1",
            expiresAt = Instant.now().plusSeconds(60)
        )
        assertTrue(active.isActiveAt(Instant.now()))
    }
}
