package com.iotabuild.campuscircle.notifications.email.infrastructure.template

data class RenderedEmail(
    val subject: String,
    val htmlBody: String,
    val textBody: String
)

object EmailTemplateRenderer {

    fun render(
        templateName: String,
        subject: String,
        data: Map<String, String>,
        supportEmail: String
    ): RenderedEmail = when (templateName) {
        TEMPLATE_SWIPE_MATCH_NOTE -> renderSwipeMatchNote(data, supportEmail)
        TEMPLATE_ADMIN_TARGETED -> renderAdminTargeted(subject, data, supportEmail)
        else -> throw IllegalArgumentException("Unsupported email template: $templateName")
    }

    private fun renderSwipeMatchNote(
        data: Map<String, String>,
        supportEmail: String
    ): RenderedEmail {
        val recipientName = data["recipientName"]?.ifBlank { "there" } ?: "there"
        val senderName = data["senderName"]?.ifBlank { "Someone on Collabit" } ?: "Someone on Collabit"
        val deepLink = "https://collabbit.in/open"
        val subject = "$senderName sent you a note on Collabit"

        val safeRecipient = escapeHtml(recipientName)
        val safeSender = escapeHtml(senderName)
        val safeSupport = escapeHtml(supportEmail)

        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <body style="font-family:Arial,sans-serif;background:#f8fafc;color:#0f172a;padding:24px;">
              <div style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:12px;padding:24px;border:1px solid #e2e8f0;">
                <h2 style="margin-top:0;color:#111827;">New Connection Note</h2>
                <p>Hi $safeRecipient,</p>
                <p><strong>$safeSender</strong> swiped right and sent you a note on Collabit.</p>
                <p style="margin:24px 0;">
                  <a href="$deepLink" style="background:#111827;color:#ffffff;text-decoration:none;padding:12px 20px;border-radius:8px;display:inline-block;">Open Collabit</a>
                </p>
                <hr style="border:none;border-top:1px solid #e2e8f0;margin:24px 0;" />
                <p style="font-size:12px;color:#64748b;">
                  Manage your swipe-note email preferences in Collabit Settings &rarr; Notifications.
                  Need help? Contact $safeSupport.
                </p>
              </div>
            </body>
            </html>
        """.trimIndent()

        val text = """
            Hi $recipientName,

            $senderName swiped right and sent you a note on Collabit.
            Open Collabit to view and reply: $deepLink

            Manage your swipe-note email preferences in Collabit Settings -> Notifications.
            Contact: $supportEmail
        """.trimIndent()

        return RenderedEmail(subject = subject, htmlBody = html, textBody = text)
    }

    private fun renderAdminTargeted(
        subject: String,
        data: Map<String, String>,
        supportEmail: String
    ): RenderedEmail {
        val recipientName = data["recipientName"]?.ifBlank { "there" } ?: "there"
        val bodyText = data["body"] ?: ""

        val safeRecipient = escapeHtml(recipientName)
        val safeSubject = escapeHtml(subject)
        val safeBodyHtml = escapeHtml(bodyText).replace("\n", "<br/>")
        val safeSupport = escapeHtml(supportEmail)

        val html = """
            <!DOCTYPE html>
            <html lang="en">
            <body style="font-family:Arial,sans-serif;background:#f8fafc;color:#0f172a;padding:24px;">
              <div style="max-width:560px;margin:0 auto;background:#ffffff;border-radius:12px;padding:24px;border:1px solid #e2e8f0;">
                <h2 style="margin-top:0;color:#111827;">$safeSubject</h2>
                <p>Hi $safeRecipient,</p>
                <div style="line-height:1.6;">$safeBodyHtml</div>
                <hr style="border:none;border-top:1px solid #e2e8f0;margin:24px 0;" />
                <p style="font-size:12px;color:#64748b;">
                  Sent by Collabit Team. Contact: $safeSupport.
                </p>
              </div>
            </body>
            </html>
        """.trimIndent()

        val text = """
            Hi $recipientName,

            $bodyText

            --
            Collabit Team ($supportEmail)
        """.trimIndent()

        return RenderedEmail(subject = subject, htmlBody = html, textBody = text)
    }

    fun escapeHtml(input: String): String = buildString(input.length) {
        for (ch in input) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    const val TEMPLATE_SWIPE_MATCH_NOTE = "SWIPE_MATCH_NOTE_V1"
    const val TEMPLATE_ADMIN_TARGETED = "ADMIN_TARGETED_V1"
}
