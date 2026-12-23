package com.iotabuild.campuscircle.voice.webhook.infrastructure

import com.iotabuild.campuscircle.voice.webhook.domain.ProcessedLiveKitWebhookEntity
import org.springframework.data.jpa.repository.JpaRepository

interface ProcessedLiveKitWebhookRepository : JpaRepository<ProcessedLiveKitWebhookEntity, String>
