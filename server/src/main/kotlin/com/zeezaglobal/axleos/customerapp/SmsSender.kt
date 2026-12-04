package com.zeezaglobal.axleos.customerapp

import org.slf4j.LoggerFactory

/**
 * A text message to a customer. Each kind carries its values separately, because Indian SMS
 * routes (DLT) only deliver pre-approved templates with variables, not free text.
 * [text] is the full message, for senders that send plain text (log, emulator).
 */
sealed interface SmsMessage {
    val text: String

    /** Sign-in code for the customer app and the job link page. */
    data class LoginCode(val code: String, val minutes: Int) : SmsMessage {
        override val text get() = "Your AxleOS code is $code. It expires in $minutes minutes. Don't share it."
    }

    /** A service-job update with the link to the customer's job page. [body] already contains [link]. */
    data class JobUpdate(val title: String, val body: String, val link: String) : SmsMessage {
        override val text get() = "AxleOS: $title. $body"
    }
}

/** Sends text messages: [Msg91SmsSender] in production, [LogSmsSender] or [EmulatorSmsSender] in development. */
fun interface SmsSender {
    suspend fun send(phone: String, message: SmsMessage)
}

/**
 * Development stand-in: writes the message to the server log instead of sending it.
 * Anyone who can read the log can sign in as any customer, so replace it before going live.
 */
class LogSmsSender : SmsSender {
    private val log = LoggerFactory.getLogger(LogSmsSender::class.java)

    override suspend fun send(phone: String, message: SmsMessage) {
        log.warn("[SMS not sent: no provider configured] to {}: {}", phone, message.text)
    }
}
