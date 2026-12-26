package com.iotabuild.campuscircle.notifications.email.infrastructure.ses

import com.iotabuild.campuscircle.notifications.email.application.port.EmailProvider
import com.iotabuild.campuscircle.notifications.email.application.port.EmailProviderResult
import com.iotabuild.campuscircle.notifications.email.application.port.EmailSendCommand
import org.slf4j.LoggerFactory
import software.amazon.awssdk.services.sesv2.SesV2Client
import software.amazon.awssdk.services.sesv2.model.AccountSuspendedException
import software.amazon.awssdk.services.sesv2.model.BadRequestException
import software.amazon.awssdk.services.sesv2.model.Body
import software.amazon.awssdk.services.sesv2.model.Content
import software.amazon.awssdk.services.sesv2.model.Destination
import software.amazon.awssdk.services.sesv2.model.EmailContent
import software.amazon.awssdk.services.sesv2.model.LimitExceededException
import software.amazon.awssdk.services.sesv2.model.MailFromDomainNotVerifiedException
import software.amazon.awssdk.services.sesv2.model.Message
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest
import software.amazon.awssdk.services.sesv2.model.SesV2Exception
import software.amazon.awssdk.services.sesv2.model.TooManyRequestsException

class SesEmailAdapter(
    private val sesV2Client: SesV2Client,
    private val fromAddress: String
) : EmailProvider {

    private val log = LoggerFactory.getLogger(SesEmailAdapter::class.java)

    override fun send(command: EmailSendCommand): EmailProviderResult {
        if (fromAddress.isBlank()) {
            return EmailProviderResult.PermanentFailure("SES_FROM_ADDRESS_NOT_CONFIGURED")
        }

        val request = SendEmailRequest.builder()
            .fromEmailAddress(fromAddress)
            .destination(
                Destination.builder()
                    .toAddresses(command.recipientEmail)
                    .build()
            )
            .content(
                EmailContent.builder()
                    .simple(
                        Message.builder()
                            .subject(Content.builder().data(command.subject).charset("UTF-8").build())
                            .body(
                                Body.builder()
                                    .html(Content.builder().data(command.htmlBody).charset("UTF-8").build())
                                    .text(Content.builder().data(command.textBody).charset("UTF-8").build())
                                    .build()
                            )
                            .build()
                    )
                    .build()
            )
            .build()

        return try {
            val response = sesV2Client.sendEmail(request)
            log.info("SES accepted email dispatchId={} messageId={}", command.dispatchId, response.messageId())
            EmailProviderResult.Sent(response.messageId())
        } catch (ex: TooManyRequestsException) {
            log.warn("SES throttled dispatchId={}", command.dispatchId)
            EmailProviderResult.RetryableFailure("SES_THROTTLED")
        } catch (ex: LimitExceededException) {
            log.warn("SES quota exceeded dispatchId={}", command.dispatchId)
            EmailProviderResult.RetryableFailure("SES_LIMIT_EXCEEDED")
        } catch (ex: MessageRejectedException) {
            log.warn("SES rejected message dispatchId={}: {}", command.dispatchId, ex.message)
            EmailProviderResult.PermanentFailure("SES_MESSAGE_REJECTED")
        } catch (ex: BadRequestException) {
            log.warn("SES bad request dispatchId={}: {}", command.dispatchId, ex.message)
            EmailProviderResult.PermanentFailure("SES_BAD_REQUEST")
        } catch (ex: MailFromDomainNotVerifiedException) {
            log.error("SES sender identity not verified dispatchId={}", command.dispatchId)
            EmailProviderResult.PermanentFailure("SES_SENDER_NOT_VERIFIED")
        } catch (ex: AccountSuspendedException) {
            log.error("SES account suspended dispatchId={}", command.dispatchId)
            EmailProviderResult.PermanentFailure("SES_ACCOUNT_SUSPENDED")
        } catch (ex: SesV2Exception) {
            val retryable = ex.statusCode() >= 500 || ex.statusCode() == 429
            log.warn(
                "SES error dispatchId={} status={} retryable={} code={} msg={}",
                command.dispatchId,
                ex.statusCode(),
                retryable,
                ex.awsErrorDetails()?.errorCode(),
                ex.awsErrorDetails()?.errorMessage()
            )
            if (retryable) {
                EmailProviderResult.RetryableFailure("SES_HTTP_${ex.statusCode()}")
            } else {
                EmailProviderResult.PermanentFailure("SES_HTTP_${ex.statusCode()}")
            }
        } catch (ex: Exception) {
            log.warn("Unexpected SES failure dispatchId={}: {}", command.dispatchId, ex.message)
            EmailProviderResult.RetryableFailure("SES_TRANSIENT_ERROR")
        }
    }
}
