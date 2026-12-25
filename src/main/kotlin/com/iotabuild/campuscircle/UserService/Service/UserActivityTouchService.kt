package com.iotabuild.campuscircle.UserService.Service

import com.fasterxml.jackson.databind.ObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.stereotype.Service
import java.util.UUID

@Service
class UserActivityTouchService(
    private val jdbcTemplate: JdbcTemplate,
    private val objectMapper: ObjectMapper
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun touchActivity(uid: String) {
        try {
            jdbcTemplate.update(
                """
                UPDATE public.users
                SET last_active_at = CURRENT_TIMESTAMP,
                    app_status = 'ACTIVE'
                WHERE id = ?
                  AND (
                      last_active_at IS NULL
                      OR last_active_at < CURRENT_TIMESTAMP - INTERVAL '5 minutes'
                      OR app_status <> 'ACTIVE'
                  )
                """.trimIndent(),
                uid
            )
        } catch (ex: Exception) {
            log.debug("Failed to touch user activity for uid={}: {}", uid, ex.message)
        }
    }

    fun markUninstalledIfNoActiveTokens(uid: String) {
        try {
            val activeCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM public.device_tokens WHERE user_id = ? AND is_active = TRUE",
                Long::class.java,
                uid
            ) ?: 0L
            if (activeCount == 0L) {
                jdbcTemplate.update(
                    "UPDATE public.users SET app_status = 'UNINSTALLED' WHERE id = ?",
                    uid
                )
            }
        } catch (ex: Exception) {
            log.debug("Failed to update uninstalled status for uid={}: {}", uid, ex.message)
        }
    }

    fun recordSignupEvent(uid: String) {
        try {
            val metadata = objectMapper.writeValueAsString(mapOf("summary" to "Signed up via Collabbit mobile"))
            jdbcTemplate.update(
                """
                INSERT INTO private.user_activity_events (
                    id, user_id, event_type, entity_type, entity_id, metadata
                ) VALUES (?, ?, 'USER_SIGNED_UP', 'USER', ?, CAST(? AS jsonb))
                """.trimIndent(),
                UUID.randomUUID(),
                uid,
                uid,
                metadata
            )
        } catch (ex: Exception) {
            log.debug("Failed to record signup event for uid={}: {}", uid, ex.message)
        }
    }
}
