package com.iotabuild.campuscircle.voice.moderation.infrastructure

import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomEventEntity
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface VoiceRoomEventRepository : JpaRepository<VoiceRoomEventEntity, UUID>
