package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.config.WhatsAppConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.future.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Sends customer messages on WhatsApp through Meta's WhatsApp Cloud API:
 * POST https://graph.facebook.com/{version}/{phone-number-id}/messages. Templates must be approved
 * in WhatsApp Manager:
 *
 * - Sign-in code ([WhatsAppConfig.otpTemplate]): category Authentication, with a "Copy code"
 *   button. Meta writes the text; the code fills body `{{1}}` and the button.
 * - Job update ([WhatsAppConfig.jobTemplate]): category Utility, body `{{1}}` (the title) and
 *   `{{2}}` (the message, which ends with the customer's link).
 *
 * Meta accepts a message before WhatsApp delivers it, so a number without WhatsApp isn't an error
 * here (it fails later, in WhatsApp Manager's insights). A message Meta refuses throws.
 */
class WhatsAppSender(
    private val config: WhatsAppConfig,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
) {
    private val log = LoggerFactory.getLogger(WhatsAppSender::class.java)

    /** False when there's no template for this kind of message. */
    fun canSend(message: SmsMessage) = templateFor(message) != null

    private fun templateFor(message: SmsMessage) = when (message) {
        is SmsMessage.LoginCode -> config.otpTemplate
        is SmsMessage.JobUpdate -> config.jobTemplate
    }

    suspend fun send(phone: String, message: SmsMessage) {
        val template = templateFor(message) ?: throw WhatsAppException("No WhatsApp template for ${message::class.simpleName}")
        val components = when (message) {
            is SmsMessage.LoginCode -> listOf(
                component("body", listOf(message.code)),
                // The "Copy code" button carries the code too.
                buildJsonObject {
                    put("type", "button")
                    put("sub_type", "url")
                    put("index", "0")
                    putJsonArray("parameters") { add(textParameter(message.code)) }
                },
            )
            is SmsMessage.JobUpdate -> listOf(component("body", listOf(message.title, message.body)))
        }
        val payload = buildJsonObject {
            put("messaging_product", "whatsapp")
            put("recipient_type", "individual")
            put("to", Msg91SmsSender.mobile(phone))
            put("type", "template")
            putJsonObject("template") {
                put("name", template)
                putJsonObject("language") { put("code", config.language) }
                putJsonArray("components") { components.forEach { add(it) } }
            }
        }
        val url = "${config.baseUrl.trimEnd('/')}/${config.apiVersion}/${config.phoneNumberId}/messages"
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(15))
            .header("Authorization", "Bearer ${config.accessToken}")
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(payload.toString()))
            .build()

        val response = http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        val reply = runCatching { Json.parseToJsonElement(response.body()).jsonObject }.getOrNull()
        val messageId = runCatching { reply?.get("messages")?.jsonArray?.first()?.jsonObject?.get("id")?.jsonPrimitive?.content }.getOrNull()
        if (response.statusCode() !in 200..299 || messageId == null) {
            // Meta's error says why: bad token, template not approved, parameter count, ...
            val error = reply?.get("error")?.toString() ?: response.body().take(300)
            throw WhatsAppException("Meta refused the WhatsApp message to ${Msg91SmsSender.masked(phone)}: HTTP ${response.statusCode()} $error")
        }
        log.info("[WhatsApp] {} sent to {} ({})", template, Msg91SmsSender.masked(phone), messageId)
    }

    private fun textParameter(value: String) = buildJsonObject {
        put("type", "text")
        put("text", JsonPrimitive(parameter(value)))
    }

    private fun component(type: String, values: List<String>) = buildJsonObject {
        put("type", type)
        putJsonArray("parameters") { values.forEach { add(textParameter(it)) } }
    }

    companion object {
        const val PARAMETER_MAX = 900

        /** WhatsApp refuses template parameters with new lines, tabs or more than 4 spaces in a row. */
        fun parameter(value: String): String = value.replace(Regex("\\s+"), " ").trim().take(PARAMETER_MAX)
    }
}

class WhatsAppException(message: String) : RuntimeException(message)

/**
 * Sends on WhatsApp when there's a template for the message (sign-in codes, job updates), and to
 * [sms] otherwise. When Meta refuses a message it goes to [sms] too, if [smsDelivers] (a real SMS
 * provider); otherwise the error is passed on, so a customer waiting for a code is told it failed.
 */
class WhatsAppFirstSender(
    private val whatsApp: WhatsAppSender,
    private val sms: SmsSender,
    private val smsDelivers: Boolean,
) : SmsSender {
    private val log = LoggerFactory.getLogger(WhatsAppFirstSender::class.java)

    override suspend fun send(phone: String, message: SmsMessage) {
        if (!whatsApp.canSend(message)) return sms.send(phone, message)
        try {
            whatsApp.send(phone, message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!smsDelivers) throw e
            log.warn("WhatsApp message failed, trying SMS instead: {}", e.message)
            sms.send(phone, message)
        }
    }
}
