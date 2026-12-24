package com.iotabuild.campuscircle.notifications.push.infrastructure.sqs

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.notifications.push.application.port.BatchPublishResult
import com.iotabuild.campuscircle.notifications.push.application.port.ClaimedPushOutboxEvent
import com.iotabuild.campuscircle.notifications.push.application.port.PushQueuePublisher
import software.amazon.awssdk.services.sqs.SqsClient
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequest
import software.amazon.awssdk.services.sqs.model.SendMessageBatchRequestEntry

class SqsPushQueuePublisher(
    private val sqsClient: SqsClient,
    private val queueUrl: String,
    private val objectMapper: ObjectMapper
) : PushQueuePublisher {

    override fun publishBatch(events: List<ClaimedPushOutboxEvent>): BatchPublishResult {
        if (events.isEmpty()) return BatchPublishResult(emptySet(), emptyMap())

        val entries = events.map { event ->
            SendMessageBatchRequestEntry.builder()
                .id(event.id.toString())
                .messageBody(objectMapper.writeValueAsString(event.envelope))
                .build()
        }

        val response = sqsClient.sendMessageBatch(
            SendMessageBatchRequest.builder()
                .queueUrl(queueUrl)
                .entries(entries)
                .build()
        )

        val succeeded = response.successful().mapTo(mutableSetOf()) { java.util.UUID.fromString(it.id()) }
        val failed = response.failed().associate {
            java.util.UUID.fromString(it.id()) to "${it.code()}: ${it.message()}"
        }
        return BatchPublishResult(succeededIds = succeeded, failed = failed)
    }
}
