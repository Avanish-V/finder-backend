package com.iotabuild.campuscircle.notifications.push.infrastructure.config

import com.fasterxml.jackson.databind.ObjectMapper
import com.iotabuild.campuscircle.notifications.push.application.port.BatchPublishResult
import com.iotabuild.campuscircle.notifications.push.application.port.ClaimedPushOutboxEvent
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import com.iotabuild.campuscircle.notifications.push.application.port.PushDeliveryStore
import com.iotabuild.campuscircle.notifications.push.application.port.PushNotificationProvider
import com.iotabuild.campuscircle.notifications.push.application.port.PushOutboxPort
import com.iotabuild.campuscircle.notifications.push.application.port.PushQueuePublisher
import com.iotabuild.campuscircle.notifications.push.application.service.ProcessPushMessageUseCase
import com.iotabuild.campuscircle.notifications.push.application.service.PublishPendingPushEventsUseCase
import com.iotabuild.campuscircle.notifications.push.infrastructure.sqs.SqsPushQueuePublisher
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.sqs.SqsClient

@Configuration
class PushNotificationConfiguration {

    private val log = LoggerFactory.getLogger(PushNotificationConfiguration::class.java)

    @Bean
    fun sqsClient(
        @Value("\${aws.region:ap-south-1}") region: String
    ): SqsClient = SqsClient.builder()
        .region(Region.of(region))
        .build()

    @Bean
    fun pushQueuePublisher(
        sqsClient: SqsClient,
        objectMapper: ObjectMapper,
        @Value("\${collabit.notifications.push.queue-url:}") queueUrl: String
    ): PushQueuePublisher {
        val resolvedUrl = queueUrl.ifBlank { System.getenv("COLLABIT_PUSH_QUEUE_URL") ?: "" }
        if (resolvedUrl.isBlank()) {
            log.warn("COLLABIT_PUSH_QUEUE_URL is not configured; push outbox events will remain PENDING until configured")
            return object : PushQueuePublisher {
                override fun publishBatch(events: List<ClaimedPushOutboxEvent>): BatchPublishResult =
                    BatchPublishResult(
                        succeededIds = emptySet(),
                        failed = events.associate { it.id to "COLLABIT_PUSH_QUEUE_URL not configured" }
                    )
            }
        }
        return SqsPushQueuePublisher(sqsClient, resolvedUrl, objectMapper)
    }

    @Bean
    fun publishPendingPushEventsUseCase(
        outboxPort: PushOutboxPort,
        queuePublisher: PushQueuePublisher
    ): PublishPendingPushEventsUseCase = PublishPendingPushEventsUseCase(outboxPort, queuePublisher)

    @Bean
    fun processPushMessageUseCase(
        deliveryStore: PushDeliveryStore,
        preferencePort: NotificationPreferencePort,
        pushProvider: PushNotificationProvider
    ): ProcessPushMessageUseCase = ProcessPushMessageUseCase(deliveryStore, preferencePort, pushProvider)
}
