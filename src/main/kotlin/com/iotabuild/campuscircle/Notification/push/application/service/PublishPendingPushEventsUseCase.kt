package com.iotabuild.campuscircle.notifications.push.application.service

import com.iotabuild.campuscircle.notifications.push.application.port.PushOutboxPort
import com.iotabuild.campuscircle.notifications.push.application.port.PushQueuePublisher
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import kotlin.math.min

class PublishPendingPushEventsUseCase(
    private val outboxPort: PushOutboxPort,
    private val queuePublisher: PushQueuePublisher
) {
    private val log = LoggerFactory.getLogger(PublishPendingPushEventsUseCase::class.java)

    fun publishNextBatch(batchSize: Int = DEFAULT_BATCH_SIZE, now: Instant = Instant.now()): Int {
        val reclaimed = outboxPort.reclaimStaleProcessing(now.minus(STALE_CLAIM_AGE))
        if (reclaimed > 0) {
            log.warn("Reclaimed {} stale PROCESSING push outbox events", reclaimed)
        }

        val claimed = outboxPort.claimPendingBatch(batchSize.coerceIn(1, MAX_SQS_BATCH_SIZE), now)
        if (claimed.isEmpty()) return 0

        val result = queuePublisher.publishBatch(claimed)
        if (result.succeededIds.isNotEmpty()) {
            outboxPort.markPublished(result.succeededIds, now)
        }

        result.failed.forEach { (eventId, error) ->
            val event = claimed.firstOrNull { it.id == eventId } ?: return@forEach
            val nextAttempt = event.attemptCount + 1
            val permanent = nextAttempt >= MAX_PUBLISH_ATTEMPTS
            val backoffSeconds = min(300L, 10L shl min(nextAttempt - 1, 5))
            outboxPort.markFailed(
                eventId = eventId,
                nextAttemptCount = nextAttempt,
                nextAttemptAt = now.plusSeconds(backoffSeconds),
                error = error.take(450),
                permanent = permanent
            )
            log.warn(
                "Push outbox publish failed eventId={} attempt={} permanent={}: {}",
                eventId,
                nextAttempt,
                permanent,
                error
            )
        }

        return result.succeededIds.size
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 10
        const val MAX_SQS_BATCH_SIZE = 10
        const val MAX_PUBLISH_ATTEMPTS = 8
        val STALE_CLAIM_AGE: Duration = Duration.ofMinutes(2)
    }
}
