package com.iotabuild.campuscircle.notifications.email

import com.iotabuild.campuscircle.notifications.email.application.port.EmailDispatchPort
import com.iotabuild.campuscircle.notifications.email.application.port.EmailProviderResult
import com.iotabuild.campuscircle.notifications.email.application.port.EmailSendCommand
import com.iotabuild.campuscircle.notifications.email.application.port.UserEmailLookupPort
import com.iotabuild.campuscircle.notifications.email.application.service.SendSwipeMatchNoteEmailUseCase
import com.iotabuild.campuscircle.notifications.email.application.service.SendTargetedAdminEmailUseCase
import com.iotabuild.campuscircle.notifications.email.domain.model.AdminEmailAuditRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchRecord
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailDispatchStatus
import com.iotabuild.campuscircle.notifications.email.domain.model.EmailRecipient
import com.iotabuild.campuscircle.notifications.email.infrastructure.ses.SesEmailAdapter
import com.iotabuild.campuscircle.notifications.email.infrastructure.template.EmailTemplateRenderer
import com.iotabuild.campuscircle.notifications.push.application.port.NotificationPreferencePort
import com.iotabuild.campuscircle.notifications.push.domain.model.NotificationPreferences
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import software.amazon.awssdk.services.sesv2.SesV2Client
import software.amazon.awssdk.services.sesv2.model.MessageRejectedException
import software.amazon.awssdk.services.sesv2.model.SendEmailRequest
import software.amazon.awssdk.services.sesv2.model.SendEmailResponse
import software.amazon.awssdk.services.sesv2.model.TooManyRequestsException
import java.time.Instant
import java.util.UUID

class EmailModuleUseCasesTest {

    private class InMemoryEmailDispatchPort : EmailDispatchPort {
        val records = mutableMapOf<String, EmailDispatchRecord>()
        val audits = mutableMapOf<UUID, AdminEmailAuditRecord>()

        override fun enqueueIfAbsent(record: EmailDispatchRecord): Boolean {
            if (records.containsKey(record.idempotencyKey)) return false
            records[record.idempotencyKey] = record
            return true
        }
        override fun claimPendingBatch(batchSize: Int, now: Instant) = emptyList<EmailDispatchRecord>()
        override fun markOutcome(id: UUID, status: EmailDispatchStatus, attemptCount: Int, nextAttemptAt: Instant?, providerMessageId: String?, error: String?) = Unit
        override fun reclaimStaleProcessing(staleBefore: Instant) = 0
        override fun saveAdminAudit(audit: AdminEmailAuditRecord) { audits[audit.id] = audit }
        override fun getAdminAudit(auditId: UUID) = audits[auditId]
        override fun countDispatchesByAudit(auditId: UUID) = emptyMap<EmailDispatchStatus, Int>()
    }

    private val lookupPort = object : UserEmailLookupPort {
        private val users = mapOf(
            "u1" to EmailRecipient("u1", "u1@collabbit.in", "Alice"),
            "u2" to EmailRecipient("u2", "u2@collabbit.in", "Bob <script>")
        )
        override fun findRecipientByUserId(userId: String) = users[userId]
        override fun findRecipientsByUserIds(userIds: Collection<String>) = userIds.mapNotNull { users[it] }
    }

    @Test
    fun `swipe match note email is idempotent and respects preference suppression`() {
        val port = InMemoryEmailDispatchPort()
        val roomId = UUID.randomUUID()
        val prefEnabled = object : NotificationPreferencePort {
            override fun getOrDefault(userId: String) = NotificationPreferences(userId, swipeNoteEmailEnabled = true)
            override fun upsert(preferences: NotificationPreferences) = preferences
        }

        val useCase = SendSwipeMatchNoteEmailUseCase(port, lookupPort, prefEnabled)
        assertTrue(useCase.enqueueForSwipeMatchNote(roomId, "u1", "u2", "Hey, let's collab!"))
        assertFalse(useCase.enqueueForSwipeMatchNote(roomId, "u1", "u2", "Duplicate retry"))
        assertEquals(1, port.records.size)
        assertEquals(EmailDispatchStatus.PENDING, port.records.values.first().status)

        val port2 = InMemoryEmailDispatchPort()
        val prefDisabled = object : NotificationPreferencePort {
            override fun getOrDefault(userId: String) = NotificationPreferences(userId, swipeNoteEmailEnabled = false)
            override fun upsert(preferences: NotificationPreferences) = preferences
        }
        assertTrue(SendSwipeMatchNoteEmailUseCase(port2, lookupPort, prefDisabled).enqueueForSwipeMatchNote(roomId, "u1", "u2", "Hi"))
        assertEquals(EmailDispatchStatus.SUPPRESSED, port2.records.values.first().status)
    }

    @Test
    fun `admin targeted email enforces recipient limit and audits submissions`() {
        val port = InMemoryEmailDispatchPort()
        val useCase = SendTargetedAdminEmailUseCase(port, lookupPort)

        val tooMany = (1..101).map { "u$it" }
        assertThrows(IllegalArgumentException::class.java) {
            useCase.submit("admin-1", tooMany, "Hello", "Body")
        }

        val res = useCase.submit("admin-1", listOf("u1", "u2", "missing"), "Update", "Line 1")
        assertEquals(2, res.queuedCount)
        assertEquals(listOf("missing"), res.missingUserIds)
        assertEquals(1, port.audits.size)
    }

    @Test
    fun `email template renderer escapes html injection`() {
        val rendered = EmailTemplateRenderer.render(
            templateName = EmailTemplateRenderer.TEMPLATE_ADMIN_TARGETED,
            subject = "Hello <img src=x onerror=alert(1)>",
            data = mapOf("recipientName" to "<script>alert(1)</script>", "body" to "Safe & sound"),
            supportEmail = "campaigns@collabbit.in"
        )
        assertFalse(rendered.htmlBody.contains("<script>"))
        assertTrue(rendered.htmlBody.contains("&lt;script&gt;alert(1)&lt;/script&gt;"))
        assertTrue(rendered.htmlBody.contains("Safe &amp; sound"))
    }

    @Test
    fun `ses adapter distinguishes retryable throttling from permanent rejection`() {
        val client = mock(SesV2Client::class.java)
        val adapter = SesEmailAdapter(client, "notifications@collabbit.in")
        val cmd = EmailSendCommand(UUID.randomUUID(), "u1@collabbit.in", "Hi", "<p>Hi</p>", "Hi")

        `when`(client.sendEmail(any(SendEmailRequest::class.java)))
            .thenReturn(SendEmailResponse.builder().messageId("ses-123").build())
        assertEquals(EmailProviderResult.Sent("ses-123"), adapter.send(cmd))

        `when`(client.sendEmail(any(SendEmailRequest::class.java)))
            .thenThrow(TooManyRequestsException.builder().message("Rate exceeded").build())
        assertTrue(adapter.send(cmd) is EmailProviderResult.RetryableFailure)

        `when`(client.sendEmail(any(SendEmailRequest::class.java)))
            .thenThrow(MessageRejectedException.builder().message("Invalid address").build())
        assertTrue(adapter.send(cmd) is EmailProviderResult.PermanentFailure)
    }
}
