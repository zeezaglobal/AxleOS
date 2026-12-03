package com.zeezaglobal.axleos.customerapp

import org.slf4j.LoggerFactory

/** Sends text messages. Plug in a real provider (MSG91, Twilio, ...) by implementing this. */
fun interface SmsSender {
    suspend fun send(phone: String, message: String)
}

/**
 * Development stand-in: writes the message to the server log instead of sending it.
 * Anyone who can read the log can sign in as any customer, so replace it before going live.
 */
class LogSmsSender : SmsSender {
    private val log = LoggerFactory.getLogger(LogSmsSender::class.java)

    override suspend fun send(phone: String, message: String) {
        log.warn("[SMS not sent: no provider configured] to {}: {}", phone, message)
    }
}
