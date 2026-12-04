package com.zeezaglobal.axleos.customerapp

import jakarta.mail.Authenticator
import jakarta.mail.Message
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.util.Properties

/** Sends plain-text email to customers: sign-in codes and job updates. */
fun interface EmailSender {
    suspend fun send(to: String, subject: String, body: String)
}

/**
 * Development stand-in: writes the email to the server log instead of sending it.
 * Anyone who can read the log can confirm any address, so set SMTP_HOST before going live.
 */
class LogEmailSender : EmailSender {
    private val log = LoggerFactory.getLogger(LogEmailSender::class.java)

    override suspend fun send(to: String, subject: String, body: String) {
        log.warn("[Email not sent: no SMTP_HOST configured] to {}: {} | {}", to, subject, body.replace('\n', ' '))
    }
}

data class SmtpConfig(
    val host: String,
    val port: Int = 587,
    val username: String? = null,
    val password: String? = null,
    /** e.g. "AxleOS <no-reply@axleos.in>". */
    val from: String,
    /** STARTTLS on 587; port 465 uses SSL from the start. */
    val startTls: Boolean = true,
) {
    // Keeps the password out of logs.
    override fun toString() = "SmtpConfig(host=$host, port=$port, username=$username, from=$from, startTls=$startTls)"
}

/** Sends through any SMTP service (Amazon SES, SendGrid, Brevo, Gmail, ...). */
class SmtpEmailSender(private val config: SmtpConfig) : EmailSender {
    private val session: Session = Session.getInstance(
        Properties().apply {
            put("mail.smtp.host", config.host)
            put("mail.smtp.port", config.port.toString())
            put("mail.smtp.auth", (config.username != null).toString())
            put("mail.smtp.starttls.enable", config.startTls.toString())
            if (config.port == 465) put("mail.smtp.ssl.enable", "true")
            put("mail.smtp.connectiontimeout", "10000")
            put("mail.smtp.timeout", "10000")
        },
        config.username?.let { user ->
            object : Authenticator() {
                override fun getPasswordAuthentication() = PasswordAuthentication(user, config.password ?: "")
            }
        },
    )

    override suspend fun send(to: String, subject: String, body: String) = withContext(Dispatchers.IO) {
        val message = MimeMessage(session).apply {
            setFrom(InternetAddress(config.from))
            setRecipient(Message.RecipientType.TO, InternetAddress(to))
            setSubject(subject, "UTF-8")
            setText(body, "UTF-8")
        }
        Transport.send(message)
    }
}
