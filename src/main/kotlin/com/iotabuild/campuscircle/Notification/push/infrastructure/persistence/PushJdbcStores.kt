package com.iotabuild.campuscircle.notifications.push.infrastructure.persistence

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.notifications.push.application.port.ClaimedPushOutboxEvent
import com.iotabuild.campuscircle.notifications.push.application.port.DeliveryClaimResult
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import com.iotabuild.campuscircle.notifications.push.application.port.PushDeliveryStore
import com.iotabuild.campuscircle.notifications.push.application.port.PushOutboxPort
import com.iotabuild.campuscircle.notifications.push.domain.model.NotificationPreferences
import com.iotabuild.campuscircle.notifications.push.domain.model.PushDeliveryStatus
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventEnvelope
import com.iotabuild.campuscircle.notifications.push.domain.model.PushOutboxStatus
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.Timestamp
import java.time.Instant
import java.util.UUID

@Repository
class PushOutboxJdbcStore(
    private val jdbcTemplate: JdbcTemplate,
    private val objectMapper: ObjectMapper
) : PushOutboxPort {

    @Transactional(propagation = Propagation.MANDATORY)
    override fun enqueue(envelope: PushEventEnvelope) {
        val payloadJson = objectMapper.writeValueAsString(envelope)
        jdbcTemplate.update(
            """
            INSERT INTO push_outbox_events (
                id, event_type, schema_version, aggregate_type, aggregate_id,
                recipient_user_id, actor_user_id, payload, status, attempt_count,
                next_attempt_at, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?, 0, ?, ?)
            """.trimIndent(),
            envelope.eventId,
            envelope.eventType,
            envelope.schemaVersion,
            envelope.aggregateType,
            envelope.aggregateId,
            envelope.recipientUserId,
            envelope.actorUserId,
            payloadJson,
            PushOutboxStatus.PENDING.name,
            Timestamp.from(envelope.occurredAt),
            Timestamp.from(envelope.occurredAt)
        )
    }

    @Transactional
    override fun claimPendingBatch(batchSize: Int, now: Instant): List<ClaimedPushOutboxEvent> {
        val nowTs = Timestamp.from(now)
        val rows = jdbcTemplate.query(
            """
            WITH candidates AS (
                SELECT id
                FROM push_outbox_events
                WHERE status = 'PENDING' AND next_attempt_at <= ?
                ORDER BY created_at ASC
                LIMIT ?
                FOR UPDATE SKIP LOCKED
            )
            UPDATE push_outbox_events e
            SET status = 'PROCESSING', locked_at = ?
            FROM candidates c
            WHERE e.id = c.id
            RETURNING e.id, e.payload::text AS payload, e.attempt_count
            """.trimIndent(),
            { rs, _ ->
                val id = UUID.fromString(rs.getString("id"))
                val envelope = objectMapper.readValue(rs.getString("payload"), PushEventEnvelope::class.java)
                val attemptCount = rs.getInt("attempt_count")
                ClaimedPushOutboxEvent(id = id, envelope = envelope, attemptCount = attemptCount)
            },
            nowTs,
            batchSize,
            nowTs
        )
        return rows
    }

    @Transactional
    override fun markPublished(eventIds: Collection<UUID>, publishedAt: Instant) {
        if (eventIds.isEmpty()) return
        val publishedTs = Timestamp.from(publishedAt)
        eventIds.forEach { id ->
            jdbcTemplate.update(
                """
                UPDATE push_outbox_events
                SET status = 'PUBLISHED', published_at = ?, locked_at = NULL, last_error = NULL
                WHERE id = ?
                """.trimIndent(),
                publishedTs,
                id
            )
        }
    }

    @Transactional
    override fun markFailed(
        eventId: UUID,
        nextAttemptCount: Int,
        nextAttemptAt: Instant,
        error: String,
        permanent: Boolean
    ) {
        val nextStatus = if (permanent) PushOutboxStatus.FAILED.name else PushOutboxStatus.PENDING.name
        jdbcTemplate.update(
            """
            UPDATE push_outbox_events
            SET status = ?, attempt_count = ?, next_attempt_at = ?, locked_at = NULL, last_error = ?
            WHERE id = ?
            """.trimIndent(),
            nextStatus,
            nextAttemptCount,
            Timestamp.from(nextAttemptAt),
            error.take(500),
            eventId
        )
    }

    @Transactional
    override fun reclaimStaleProcessing(staleBefore: Instant): Int {
        return jdbcTemplate.update(
            """
            UPDATE push_outbox_events
            SET status = 'PENDING', locked_at = NULL
            WHERE status = 'PROCESSING' AND locked_at < ?
            """.trimIndent(),
            Timestamp.from(staleBefore)
        )
    }
}

@Repository
class PushDeliveryJdbcStore(
    private val jdbcTemplate: JdbcTemplate
) : PushDeliveryStore {

    @Transactional
    override fun tryClaim(
        eventId: UUID,
        recipientUserId: String,
        channel: String,
        staleBefore: Instant
    ): DeliveryClaimResult {
        val nowTs = Timestamp.from(Instant.now())
        val inserted = jdbcTemplate.update(
            """
            INSERT INTO push_deliveries (
                id, event_id, recipient_user_id, channel, status, attempt_count, created_at, updated_at
            ) VALUES (?, ?, ?, ?, 'PROCESSING', 1, ?, ?)
            ON CONFLICT (event_id, recipient_user_id, channel) DO NOTHING
            """.trimIndent(),
            UUID.randomUUID(),
            eventId,
            recipientUserId,
            channel,
            nowTs,
            nowTs
        )
        if (inserted == 1) {
            return DeliveryClaimResult.CLAIMED
        }

        val currentStatus = jdbcTemplate.query(
            """
            SELECT status, updated_at
            FROM push_deliveries
            WHERE event_id = ? AND recipient_user_id = ? AND channel = ?
            FOR UPDATE
            """.trimIndent(),
            { rs, _ ->
                rs.getString("status") to rs.getTimestamp("updated_at").toInstant()
            },
            eventId,
            recipientUserId,
            channel
        ).firstOrNull() ?: return DeliveryClaimResult.CLAIMED

        val (status, updatedAt) = currentStatus
        return when (status) {
            PushDeliveryStatus.SENT.name,
            PushDeliveryStatus.SUPPRESSED.name,
            PushDeliveryStatus.PERMANENT_FAILURE.name -> DeliveryClaimResult.ALREADY_SENT_OR_SUPPRESSED
            PushDeliveryStatus.PROCESSING.name -> {
                if (updatedAt.isBefore(staleBefore)) {
                    jdbcTemplate.update(
                        """
                        UPDATE push_deliveries
                        SET status = 'PROCESSING', attempt_count = attempt_count + 1, updated_at = ?
                        WHERE event_id = ? AND recipient_user_id = ? AND channel = ?
                        """.trimIndent(),
                        nowTs,
                        eventId,
                        recipientUserId,
                        channel
                    )
                    DeliveryClaimResult.CLAIMED
                } else {
                    DeliveryClaimResult.IN_PROGRESS
                }
            }
            else -> {
                jdbcTemplate.update(
                    """
                    UPDATE push_deliveries
                    SET status = 'PROCESSING', attempt_count = attempt_count + 1, updated_at = ?
                    WHERE event_id = ? AND recipient_user_id = ? AND channel = ?
                    """.trimIndent(),
                    nowTs,
                    eventId,
                    recipientUserId,
                    channel
                )
                DeliveryClaimResult.CLAIMED
            }
        }
    }

    @Transactional
    override fun updateStatus(
        eventId: UUID,
        recipientUserId: String,
        status: PushDeliveryStatus,
        providerMessageId: String?,
        error: String?,
        channel: String
    ) {
        val nowTs = Timestamp.from(Instant.now())
        val updated = jdbcTemplate.update(
            """
            UPDATE push_deliveries
            SET status = ?, provider_message_id = COALESCE(?, provider_message_id), last_error = ?, updated_at = ?
            WHERE event_id = ? AND recipient_user_id = ? AND channel = ?
            """.trimIndent(),
            status.name,
            providerMessageId,
            error?.take(500),
            nowTs,
            eventId,
            recipientUserId,
            channel
        )
        if (updated == 0) {
            jdbcTemplate.update(
                """
                INSERT INTO push_deliveries (
                    id, event_id, recipient_user_id, channel, status, provider_message_id, last_error, attempt_count, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, 1, ?, ?)
                ON CONFLICT (event_id, recipient_user_id, channel) DO UPDATE
                SET status = EXCLUDED.status,
                    provider_message_id = COALESCE(EXCLUDED.provider_message_id, push_deliveries.provider_message_id),
                    last_error = EXCLUDED.last_error,
                    updated_at = EXCLUDED.updated_at
                """.trimIndent(),
                UUID.randomUUID(),
                eventId,
                recipientUserId,
                channel,
                status.name,
                providerMessageId,
                error?.take(500),
                nowTs,
                nowTs
            )
        }
    }
}

@Repository
class NotificationPreferenceJdbcStore(
    private val jdbcTemplate: JdbcTemplate
) : NotificationPreferencePort {

    override fun getOrDefault(userId: String): NotificationPreferences {
        return jdbcTemplate.query(
            """
            SELECT user_id, push_enabled, chat_push_enabled, match_push_enabled,
                   collab_push_enabled, feed_push_enabled, swipe_note_email_enabled
            FROM notification_preferences
            WHERE user_id = ?
            """.trimIndent(),
            { rs, _ ->
                NotificationPreferences(
                    userId = rs.getString("user_id"),
                    pushEnabled = rs.getBoolean("push_enabled"),
                    chatPushEnabled = rs.getBoolean("chat_push_enabled"),
                    matchPushEnabled = rs.getBoolean("match_push_enabled"),
                    collabPushEnabled = rs.getBoolean("collab_push_enabled"),
                    feedPushEnabled = rs.getBoolean("feed_push_enabled"),
                    swipeNoteEmailEnabled = rs.getBoolean("swipe_note_email_enabled")
                )
            },
            userId
        ).firstOrNull() ?: NotificationPreferences(userId = userId)
    }

    @Transactional
    override fun upsert(preferences: NotificationPreferences): NotificationPreferences {
        jdbcTemplate.update(
            """
            INSERT INTO notification_preferences (
                user_id, push_enabled, chat_push_enabled, match_push_enabled,
                collab_push_enabled, feed_push_enabled, swipe_note_email_enabled, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (user_id) DO UPDATE SET
                push_enabled = EXCLUDED.push_enabled,
                chat_push_enabled = EXCLUDED.chat_push_enabled,
                match_push_enabled = EXCLUDED.match_push_enabled,
                collab_push_enabled = EXCLUDED.collab_push_enabled,
                feed_push_enabled = EXCLUDED.feed_push_enabled,
                swipe_note_email_enabled = EXCLUDED.swipe_note_email_enabled,
                updated_at = EXCLUDED.updated_at
            """.trimIndent(),
            preferences.userId,
            preferences.pushEnabled,
            preferences.chatPushEnabled,
            preferences.matchPushEnabled,
            preferences.collabPushEnabled,
            preferences.feedPushEnabled,
            preferences.swipeNoteEmailEnabled,
            Timestamp.from(Instant.now())
        )
        return preferences
    }
}
