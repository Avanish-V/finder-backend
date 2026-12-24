package com.iotabuild.campuscircle.notifications.email.infrastructure.lambda

import com.amazonaws.services.lambda.runtime.Context
import com.amazonaws.services.lambda.runtime.RequestHandler
import com.iotabuild.campuscircle.notifications.email.application.service.ProcessPendingEmailDispatchesUseCase
import com.iotabuild.campuscircle.realtime.apigateway.WebSocketSpringContext
import org.slf4j.LoggerFactory

class EmailDispatchSchedulerHandler(
    private val processorProvider: () -> ProcessPendingEmailDispatchesUseCase = { WebSocketSpringContext.getBean() }
) : RequestHandler<Map<String, Any>, Map<String, Any>> {

    private val log = LoggerFactory.getLogger(EmailDispatchSchedulerHandler::class.java)

    override fun handleRequest(input: Map<String, Any>?, context: Context?): Map<String, Any> {
        val processor = processorProvider()
        val sentCount = processor.processNextBatch()
        log.info("Email dispatcher run completed sentCount={}", sentCount)
        return mapOf("sentCount" to sentCount)
    }
}
