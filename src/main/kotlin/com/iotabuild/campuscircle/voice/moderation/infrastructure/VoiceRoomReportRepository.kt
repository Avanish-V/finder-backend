package com.iotabuild.campuscircle.voice.moderation.infrastructure

import com.iotabuild.campuscircle.voice.moderation.domain.VoiceRoomReportEntity
import org.springframework.data.jpa.repository.JpaRepository
import java.time.Instant
import java.util.UUID

interface VoiceRoomReportRepository : JpaRepository<VoiceRoomReportEntity, UUID> {
    fun countByReporterIdAndCreatedAtAfter(reporterId: String, after: Instant): Long
}
