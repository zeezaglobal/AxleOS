package com.zeezaglobal.axleos.customerapp

import com.sun.net.httpserver.HttpServer
import com.zeezaglobal.axleos.config.Msg91Config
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
import kotlin.test.assertTrue

/** Runs [Msg91SmsSender] against a local stand-in for MSG91's Flow API. */
class Msg91SmsSenderTest {
    private class Seen(val authKey: String?, val body: JsonObject)

    private val seen = mutableListOf<Seen>()
    private var status = 200
    private var reply = """{"type":"success","message":"3567686a6d38343134313635"}"""

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/api/v5/flow") { exchange ->
            val body = Json.parseToJsonElement(exchange.requestBody.readBytes().decodeToString()).jsonObject
            seen += Seen(exchange.requestHeaders.getFirst("authkey"), body)
            val bytes = reply.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    @AfterTest
    fun stop() = server.stop(0)

    private fun sender(jobTemplate: String? = "job-template") = Msg91SmsSender(
        Msg91Config(
            authKey = "test-auth-key",
            otpTemplateId = "otp-template",
            jobTemplateId = jobTemplate,
            baseUrl = "http://127.0.0.1:${server.address.port}",
        ),
    )

    private fun JsonObject.recipient() = getValue("recipients").jsonArray.single().jsonObject
    private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

    @Test
    fun loginCodeUsesTheOtpTemplate() = runBlocking {
        sender().send("+919847012345", SmsMessage.LoginCode("482913", minutes = 5))

        val request = seen.single()
        assertEquals("test-auth-key", request.authKey)
        assertEquals("otp-template", request.body.text("template_id"))
        assertEquals("0", request.body.text("short_url"))
        val to = request.body.recipient()
        assertEquals("919847012345", to.text("mobiles"))
        assertEquals("482913", to.text("otp"))
        assertEquals("5", to.text("minutes"))
    }

    @Test
    fun jobUpdateSendsAShortTitleAndTheLink() = runBlocking {
        val link = "https://axleos.zeezaglobal.ca/v/abc123"
        sender().send(
            "+919847012345",
            SmsMessage.JobUpdate("Updated quote for KL07AB1234: ₹3,300.00", "Ravi inspected your Swift. Approve: $link", link),
        )

        val request = seen.single()
        assertEquals("job-template", request.body.text("template_id"))
        assertEquals("1", request.body.text("short_url"))
        val to = request.body.recipient()
        assertEquals(link, to.text("link"))
        assertEquals(Msg91SmsSender.TITLE_MAX, to.text("title").length)
        assertTrue(to.text("title").startsWith("Updated quote for KL07AB1234"))
    }

    @Test
    fun jobUpdateWithoutATemplateIsOnlyLogged() = runBlocking {
        sender(jobTemplate = null).send("+919847012345", SmsMessage.JobUpdate("Title", "Body", "https://x.test/v/1"))
        assertEquals(0, seen.size)
    }

    @Test
    fun anMsg91ErrorThrows() {
        reply = """{"type":"error","message":"Template ID Missing or Invalid Template"}"""
        val e = assertFailsWith<Msg91Exception> {
            runBlocking { sender().send("+919847012345", SmsMessage.LoginCode("111111", 5)) }
        }
        assertTrue("Invalid Template" in e.message!!, e.message)
        assertTrue("12345" !in e.message!! && "2345" in e.message!!, "phone is masked: ${e.message}")
    }

    @Test
    fun anHttpErrorThrows() {
        status = 401
        reply = """{"type":"error","message":"Authentication failure"}"""
        assertFailsWith<Msg91Exception> {
            runBlocking { sender().send("+919847012345", SmsMessage.LoginCode("111111", 5)) }
        }
    }
}
