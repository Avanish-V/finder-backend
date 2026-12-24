package com.iotabuild.campuscircle.notifications.push.infrastructure.lambda

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.amazonaws.services.lambda.runtime.events.SQSBatchResponse
import com.amazonaws.services.lambda.runtime.events.SQSEvent
import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.notifications.push.application.service.ProcessPushMessageUseCase
import com.iotabuild.campuscircle.notifications.push.application.service.PushProcessOutcome
import com.iotabuild.campuscircle.notifications.push.application.service.PublishPendingPushEventsUseCase
import com.iotabuild.campuscircle.notifications.push.domain.model.PushEventEnvelope
import com.iotabuild.campuscircle.realtime.apigateway.WebSocketSpringContext
import org.slf4j.LoggerFactory

class PushOutboxPublisherHandler(
    private val publisherProvider: () -> PublishPendingPushEventsUseCase = { WebSocketSpringContext.getBean() }
) : RequestHandler<Map<String, Any>, Map<String, Any>> {

    private val log = LoggerFactory.getLogger(PushOutboxPublisherHandler::class.java)

    override fun handleRequest(input: Map<String, Any>?, context: Context?): Map<String, Any> {
        val publisher = publisherProvider()
        var totalPublished = 0
        repeat(MAX_BATCHES_PER_INVOCATION) {
            val published = publisher.publishNextBatch(PublishPendingPushEventsUseCase.DEFAULT_BATCH_SIZE)
            totalPublished += published
            if (published == 0) {
                log.debug("Push outbox drain complete totalPublished={}", totalPublished)
                return mapOf("publishedCount" to totalPublished)
            }
        }
        log.info("Push outbox publisher finished max batches totalPublished={}", totalPublished)
        return mapOf("publishedCount" to totalPublished)
    }

    companion object {
        private const val MAX_BATCHES_PER_INVOCATION = 10
    }
}

class PushWorkerHandler(
    private val processorProvider: () -> ProcessPushMessageUseCase = { WebSocketSpringContext.getBean() },
    private val objectMapperProvider: () -> ObjectMapper = { WebSocketSpringContext.getBean() }
) : RequestHandler<SQSEvent, SQSBatchResponse> {

    private val log = LoggerFactory.getLogger(PushWorkerHandler::class.java)

    override fun handleRequest(event: SQSEvent?, context: Context?): SQSBatchResponse {
        val records = event?.records.orEmpty()
        if (records.isEmpty()) {
            return SQSBatchResponse(emptyList())
        }

        val processor = processorProvider()
        val mapper = objectMapperProvider()
        val failures = mutableListOf<SQSBatchResponse.BatchItemFailure>()

        for (record in records) {
            val envelope = try {
                mapper.readValue(record.body, PushEventEnvelope::class.java)
            } catch (ex: Exception) {
                log.error("Malformed SQS push messageId={}, acknowledging to avoid infinite retry", record.messageId, ex)
                continue
            }

            try {
                when (val outcome = processor.process(envelope)) {
                    PushProcessOutcome.Ack -> Unit
                    is PushProcessOutcome.Retry -> {
                        log.warn("Marking SQS messageId={} eventId={} for retry: {}", record.messageId, envelope.eventId, outcome.reason)
                        failures.add(SQSBatchResponse.BatchItemFailure(record.messageId))
                    }
                }
            } catch (ex: Exception) {
                log.error("Transient failure processing SQS messageId={} eventId={}", record.messageId, envelope.eventId, ex)
                failures.add(SQSBatchResponse.BatchItemFailure(record.messageId))
            }
        }

        return SQSBatchResponse(failures)
    }
}
