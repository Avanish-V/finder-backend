package com.iotabuild.campuscircle.notifications.email.infrastructure.config

import com.iotabuild.campuscircle.notifications.email.application.port.EmailDispatchPort
import com.iotabuild.campuscircle.notifications.email.application.port.EmailProvider
import com.iotabuild.campuscircle.notifications.email.application.port.UserEmailLookupPort
import com.iotabuild.campuscircle.notifications.email.application.service.ProcessPendingEmailDispatchesUseCase
import com.iotabuild.campuscircle.notifications.email.application.service.SendSwipeMatchNoteEmailUseCase
import com.iotabuild.campuscircle.notifications.email.application.service.SendTargetedAdminEmailUseCase
import com.iotabuild.campuscircle.notifications.email.infrastructure.ses.SesEmailAdapter
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import org.springframework.beans.factory.annotation.Value
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.sesv2.SesV2Client

@Configuration
class EmailNotificationConfiguration {

    @Bean
    fun sesV2Client(
        @Value("\${aws.ses.region:ap-south-1}") region: String
    ): SesV2Client = SesV2Client.builder()
        .region(Region.of(region))
        .build()

    @Bean
    fun emailProvider(
        sesV2Client: SesV2Client,
        @Value("\${collabit.notifications.email.from-address:notifications@collabbit.in}") fromAddress: String
    ): EmailProvider {
        val resolvedFrom = System.getenv("COLLABIT_SES_FROM_ADDRESS")?.takeIf { it.isNotBlank() } ?: fromAddress
        return SesEmailAdapter(sesV2Client = sesV2Client, fromAddress = resolvedFrom)
    }

    @Bean
    fun sendSwipeMatchNoteEmailUseCase(
        emailDispatchPort: EmailDispatchPort,
        userEmailLookupPort: UserEmailLookupPort,
        preferencePort: NotificationPreferencePort
    ): SendSwipeMatchNoteEmailUseCase = SendSwipeMatchNoteEmailUseCase(
        emailDispatchPort = emailDispatchPort,
        userEmailLookupPort = userEmailLookupPort,
        preferencePort = preferencePort
    )

    @Bean
    fun sendTargetedAdminEmailUseCase(
        emailDispatchPort: EmailDispatchPort,
        userEmailLookupPort: UserEmailLookupPort
    ): SendTargetedAdminEmailUseCase = SendTargetedAdminEmailUseCase(
        emailDispatchPort = emailDispatchPort,
        userEmailLookupPort = userEmailLookupPort
    )

    @Bean
    fun processPendingEmailDispatchesUseCase(
        emailDispatchPort: EmailDispatchPort,
        emailProvider: EmailProvider,
        @Value("\${collabit.notifications.email.support-address:campaigns@collabbit.in}") supportEmail: String
    ): ProcessPendingEmailDispatchesUseCase {
        val resolvedSupport = System.getenv("COLLABIT_SES_SUPPORT_ADDRESS")?.takeIf { it.isNotBlank() } ?: supportEmail
        return ProcessPendingEmailDispatchesUseCase(
            emailDispatchPort = emailDispatchPort,
            emailProvider = emailProvider,
            supportEmail = resolvedSupport
        )
    }
}
