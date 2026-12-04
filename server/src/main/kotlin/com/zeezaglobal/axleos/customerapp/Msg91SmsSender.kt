package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.config.Msg91Config
import kotlinx.coroutines.future.await
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/**
 * Sends texts through MSG91's Flow API (https://control.msg91.com/api/v5/flow), one DLT-approved
 * template per kind of message. Template variables (must match the names in the MSG91 templates):
 *
 * - Login code ([Msg91Config.otpTemplateId]): `otp`, `minutes`
 *   e.g. "Your AxleOS code is ##otp##. It expires in ##minutes## minutes. Don't share it."
 * - Job update ([Msg91Config.jobTemplateId]): `title`, `link`
 *   e.g. "AxleOS: ##title##. Details: ##link##"
 *
 * Job updates are optional: without a job template they are only logged (push and the in-app
 * inbox still reach the customer). A login code that can't be sent throws, so the caller can
 * tell the customer to try again.
 */
class Msg91SmsSender(
    private val config: Msg91Config,
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
) : SmsSender {
    private val log = LoggerFactory.getLogger(Msg91SmsSender::class.java)
    private val fallback = LogSmsSender()

    override suspend fun send(phone: String, message: SmsMessage) {
        when (message) {
            is SmsMessage.LoginCode -> flow(
                templateId = config.otpTemplateId,
                phone = phone,
                variables = mapOf("otp" to message.code, "minutes" to message.minutes.toString()),
                shortUrl = false,
            )
            is SmsMessage.JobUpdate -> {
                val template = config.jobTemplateId
                if (template == null) {
                    log.info("[SMS] no MSG91_JOB_TEMPLATE_ID set: job update to {} only logged", phone)
                    fallback.send(phone, message)
                    return
                }
                flow(
                    templateId = template,
                    phone = phone,
                    // DLT variables are short (usually up to 30 characters).
                    variables = mapOf("title" to message.title.take(TITLE_MAX), "link" to message.link),
                    shortUrl = config.shortUrl,
                )
            }
        }
    }

    private suspend fun flow(templateId: String, phone: String, variables: Map<String, String>, shortUrl: Boolean) {
        val body = buildJsonObject {
            put("template_id", templateId)
            put("short_url", if (shortUrl) "1" else "0")
            put("recipients", buildJsonArray {
                add(JsonObject(mapOf("mobiles" to JsonPrimitive(mobile(phone))) + variables.mapValues { JsonPrimitive(it.value) }))
            })
        }
        val request = HttpRequest.newBuilder(URI.create(config.baseUrl.trimEnd('/') + "/api/v5/flow"))
            .timeout(Duration.ofSeconds(15))
            .header("authkey", config.authKey)
            .header("accept", "application/json")
            .header("content-type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
            .build()

        val response = http.sendAsync(request, HttpResponse.BodyHandlers.ofString()).await()
        val type = runCatching { Json.parseToJsonElement(response.body()).jsonObject["type"]?.jsonPrimitive?.content }.getOrNull()
        if (response.statusCode() !in 200..299 || type != "success") {
            // MSG91's message explains the problem (bad template, DLT mismatch, no balance...).
            throw Msg91Exception("MSG91 refused the SMS to ${masked(phone)}: HTTP ${response.statusCode()} ${response.body().take(300)}")
        }
        log.info("[SMS] sent through MSG91 to {} (template {})", masked(phone), templateId)
    }

    companion object {
        const val TITLE_MAX = 30

        /** MSG91 wants the country code without "+", e.g. "919847012345". */
        fun mobile(phone: String): String = phone.filter(Char::isDigit)

        internal fun masked(phone: String) = phone.dropLast(4).replace(Regex("\\d"), "•") + phone.takeLast(4)
    }
}

class Msg91Exception(message: String) : RuntimeException(message)
