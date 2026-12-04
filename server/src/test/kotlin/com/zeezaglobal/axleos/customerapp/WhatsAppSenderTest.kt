package com.zeezaglobal.axleos.customerapp

import com.sun.net.httpserver.HttpServer
import com.zeezaglobal.axleos.config.AppConfig
import com.zeezaglobal.axleos.config.WhatsAppConfig
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.InetSocketAddress
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs [WhatsAppSender] against a local stand-in for Meta's WhatsApp Cloud API. */
class WhatsAppSenderTest {
    private class Seen(val path: String, val authorization: String?, val body: JsonObject)

    private val seen = mutableListOf<Seen>()
    private var status = 200
    private var reply = """{"messaging_product":"whatsapp","contacts":[{"input":"919847012345","wa_id":"919847012345"}],"messages":[{"id":"wamid.HBgM"}]}"""

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            val body = Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
            seen += Seen(exchange.requestURI.path, exchange.requestHeaders.getFirst("Authorization"), body)
            val bytes = reply.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun whatsApp(otpTemplate: String? = "axleos_login_code", jobTemplate: String? = "axleos_job_update") = WhatsAppSender(
        WhatsAppConfig(
            accessToken = "test-token",
            phoneNumberId = "1234567890",
            otpTemplate = otpTemplate,
            jobTemplate = jobTemplate,
            baseUrl = "http://127.0.0.1:${server.address.port}",
        ),
    )

    private val update = SmsMessage.JobUpdate(
        "Quote for KL07AB1234",
        "Ravi inspected your Swift.\n\nApprove:   https://x.test/v/1",
        "https://x.test/v/1",
    )

    private fun JsonObject.obj(key: String) = getValue(key).jsonObject
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun jobUpdateUsesTheTemplateWithTitleAndMessage() = runBlocking {
        whatsApp().send("+919847012345", update)

        val request = seen.single()
        assertEquals("/${WhatsAppConfig.DEFAULT_API_VERSION}/1234567890/messages", request.path)
        assertEquals("Bearer test-token", request.authorization)
        assertEquals("whatsapp", request.body.text("messaging_product"))
        assertEquals("919847012345", request.body.text("to"))
        assertEquals("template", request.body.text("type"))
        val template = request.body.obj("template")
        assertEquals("axleos_job_update", template.text("name"))
        assertEquals("en", template.obj("language").text("code"))
        val body = template.getValue("components").jsonArray.single().jsonObject
        assertEquals("body", body.text("type"))
        val values = body.getValue("parameters").jsonArray.map { it.jsonObject.text("text") }
        // WhatsApp refuses new lines and long runs of spaces in parameters.
        assertEquals(listOf("Quote for KL07AB1234", "Ravi inspected your Swift. Approve: https://x.test/v/1"), values)
    }

    @Test
    fun signInCodeUsesTheAuthenticationTemplateWithACopyCodeButton() = runBlocking {
        whatsApp().send("+919847012345", SmsMessage.LoginCode("482913", minutes = 5))

        val template = seen.single().body.obj("template")
        assertEquals("axleos_login_code", template.text("name"))
        val (body, button) = template.getValue("components").jsonArray.map { it.jsonObject }
        assertEquals("body", body.text("type"))
        assertEquals("482913", body.getValue("parameters").jsonArray.single().jsonObject.text("text"))
        assertEquals("button", button.text("type"))
        assertEquals("url", button.text("sub_type"))
        assertEquals("0", button.text("index"))
        assertEquals("482913", button.getValue("parameters").jsonArray.single().jsonObject.text("text"))
    }

    @Test
    fun aMetaErrorThrowsWithoutThePhoneNumber() {
        status = 400
        reply = """{"error":{"message":"(#132001) Template name does not exist in the translation","type":"OAuthException","code":132001}}"""
        val e = assertFailsWith<WhatsAppException> { runBlocking { whatsApp().send("+919847012345", update) } }
        assertTrue("132001" in e.message!!, e.message)
        assertTrue("12345" !in e.message!!.substringBefore("HTTP"), "phone is masked: ${e.message}")
    }

    @Test
    fun aReplyWithoutAMessageIdThrows() {
        reply = """{"messaging_product":"whatsapp"}"""
        assertFailsWith<WhatsAppException> { runBlocking { whatsApp().send("+919847012345", update) } }
    }

    @Test
    fun messagesWithoutATemplateGoBySms() = runBlocking {
        val texted = mutableListOf<SmsMessage>()
        val sender = WhatsAppFirstSender(whatsApp(otpTemplate = null), { _, m -> texted += m }, smsDelivers = true)
        sender.send("+919847012345", update)
        sender.send("+919847012345", SmsMessage.LoginCode("123456", 5))
        assertEquals(1, seen.size)
        assertEquals(listOf<SmsMessage>(SmsMessage.LoginCode("123456", 5)), texted)
    }

    @Test
    fun aRefusedWhatsAppJobUpdateGoesBySmsInstead() = runBlocking {
        status = 401
        reply = """{"error":{"message":"Invalid OAuth access token","code":190}}"""
        val texted = mutableListOf<SmsMessage>()
        WhatsAppFirstSender(whatsApp(), { _, m -> texted += m }, smsDelivers = true).send("+919847012345", update)
        assertEquals(1, seen.size)
        assertEquals(listOf<SmsMessage>(update), texted)
    }

    @Test
    fun aRefusedCodeIsAnErrorWhenThereIsNoRealSms() {
        status = 401
        reply = """{"error":{"message":"Invalid OAuth access token","code":190}}"""
        val texted = mutableListOf<SmsMessage>()
        val sender = WhatsAppFirstSender(whatsApp(), { _, m -> texted += m }, smsDelivers = false)
        // The customer must be told the code didn't go, not left waiting for it.
        assertFailsWith<WhatsAppException> { runBlocking { sender.send("+919847012345", SmsMessage.LoginCode("111111", 5)) } }
        assertTrue(texted.isEmpty())
    }

    @Test
    fun configIsReadFromTheEnvironment() {
        val env = mapOf(
            "JWT_SECRET" to "x".repeat(40),
            "WHATSAPP_ACCESS_TOKEN" to "secret-token",
            "WHATSAPP_PHONE_NUMBER_ID" to "1234567890",
            "WHATSAPP_OTP_TEMPLATE" to "axleos_login_code",
            "WHATSAPP_JOB_TEMPLATE" to "axleos_job_update",
        )
        val config = AppConfig.fromEnv { env[it] }
        assertNull(config.msg91)
        assertEquals("1234567890", config.whatsApp?.phoneNumberId)
        assertEquals("axleos_login_code", config.whatsApp?.otpTemplate)
        assertEquals("axleos_login_code", AppConfig.fromEnv { (env - "WHATSAPP_JOB_TEMPLATE")[it] }.whatsApp?.otpTemplate)
        assertEquals("en", config.whatsApp?.language)
        assertFalse("secret-token" in config.whatsApp.toString())
        assertNull(AppConfig.fromEnv { (env - "WHATSAPP_ACCESS_TOKEN")[it] }.whatsApp)

        assertFailsWith<IllegalArgumentException> { AppConfig.fromEnv { (env - "WHATSAPP_JOB_TEMPLATE" - "WHATSAPP_OTP_TEMPLATE")[it] } }
        assertFailsWith<IllegalArgumentException> { AppConfig.fromEnv { (env - "WHATSAPP_PHONE_NUMBER_ID")[it] } }
    }
}
