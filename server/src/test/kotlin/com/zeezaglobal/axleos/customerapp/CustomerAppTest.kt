package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.FirebaseSignInRequest
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.plugins.Unauthorized
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Keeps every text, and the last sign-in code sent to each phone. */
internal class FakeSms : SmsSender {
    val codes = mutableMapOf<String, String>()
    val messages = mutableListOf<Pair<String, String>>()
    override suspend fun send(phone: String, message: SmsMessage) {
        messages += phone to message.text
        if (message is SmsMessage.LoginCode) codes[phone] = message.code
    }
}

class CustomerAppTest {

    private suspend inline fun <reified T> HttpClient.postJson(path: String, body: T, token: String? = null): HttpResponse =
        post(path) {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    /** A workshop owner who has recorded a customer on 98470 12345 with one car. */
    private suspend fun HttpClient.workshopWithCustomer(): TokenResponse {
        val owner = postJson("/auth/register", RegisterRequest("Owner", "owner@a.test", PASSWORD, "Axle Motors")).body<TokenResponse>()
        val branchId = owner.user.branchIds.single()
        val customer = postJson("/customers", CreateCustomerRequest(branchId, "Anu", "98470 12345"), owner.accessToken).body<CustomerDto>()
        assertEquals("+919847012345", customer.phone)
        val car = postJson("/vehicles", CreateVehicleRequest(customer.id, "KL07AB1234", "Maruti", "Swift", 2019), owner.accessToken)
        assertEquals(HttpStatusCode.Created, car.status, car.bodyAsText())
        return owner
    }

    private suspend fun HttpClient.signIn(sms: FakeSms, phone: String): CustomerTokenResponse {
        assertEquals(HttpStatusCode.NoContent, postJson("/customer-auth/request-code", RequestCodeRequest(phone)).status)
        val code = sms.codes.values.last()
        val response = postJson("/customer-auth/verify", VerifyCodeRequest(phone, code))
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        return response.body()
    }

    @Test
    fun customerSignsInWithAnSmsCodeAndSeesOnlyTheirVehicles() {
        val sms = FakeSms()
        authTest(sms = sms) { client ->
            client.workshopWithCustomer()
            // Typed differently from how the workshop entered it; both mean the same number.
            val session = client.signIn(sms, "+91 9847012345")
            assertEquals("Anu", session.profile.name)
            assertEquals(listOf("Axle Motors"), session.profile.workshops)

            val vehicles = client.get("/customer/vehicles") { bearerAuth(session.accessToken) }.body<List<MyVehicleDto>>()
            assertEquals(listOf("KL07AB1234"), vehicles.map { it.registrationNumber })
            assertEquals("Axle Motors", vehicles.single().workshopName)

            // Someone else's number sees nothing.
            val stranger = client.signIn(sms, "9000000000")
            assertEquals("", stranger.profile.name)
            assertEquals(emptyList(), client.get("/customer/vehicles") { bearerAuth(stranger.accessToken) }.body<List<MyVehicleDto>>())
        }
    }

    @Test
    fun customerAndStaffTokensDontCross() {
        val sms = FakeSms()
        authTest(sms = sms) { client ->
            val owner = client.workshopWithCustomer()
            val customer = client.signIn(sms, "9847012345")
            assertEquals(HttpStatusCode.Unauthorized, client.get("/customers") { bearerAuth(customer.accessToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me") { bearerAuth(customer.accessToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/customer/vehicles") { bearerAuth(owner.accessToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/customer/me").status)
        }
    }

    @Test
    fun wrongCodesFailAndTooManyGuessesKillTheCode() {
        val sms = FakeSms()
        authTest(sms = sms) { client ->
            val phone = "9847012345"
            client.postJson("/customer-auth/request-code", RequestCodeRequest(phone))
            val code = sms.codes.values.single()
            val wrong = if (code == "000000") "111111" else "000000"
            repeat(CustomerAppService.MAX_ATTEMPTS) {
                assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/verify", VerifyCodeRequest(phone, wrong)).status)
            }
            // The right code no longer works after five wrong guesses.
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/verify", VerifyCodeRequest(phone, code)).status)
        }
    }

    @Test
    fun codesWorkOnceAndCantBeResentStraightAway() {
        val sms = FakeSms()
        authTest(sms = sms) { client ->
            val phone = "9847012345"
            client.postJson("/customer-auth/request-code", RequestCodeRequest(phone))
            assertEquals(HttpStatusCode.TooManyRequests, client.postJson("/customer-auth/request-code", RequestCodeRequest(phone)).status)
            val code = sms.codes.values.single()
            assertEquals(HttpStatusCode.OK, client.postJson("/customer-auth/verify", VerifyCodeRequest(phone, code)).status)
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/verify", VerifyCodeRequest(phone, code)).status)
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer-auth/request-code", RequestCodeRequest("123")).status)
        }
    }

    @Test
    fun refreshTokensRotateAndReuseEndsSessions() {
        val sms = FakeSms()
        authTest(sms = sms) { client ->
            val first = client.signIn(sms, "9847012345")
            val second = client.postJson("/customer-auth/refresh", RefreshRequest(first.refreshToken))
            assertEquals(HttpStatusCode.OK, second.status)
            val renewed = second.body<CustomerTokenResponse>()
            assertTrue(renewed.refreshToken != first.refreshToken)
            // Replaying the old token looks like theft: it fails and the new one stops working too.
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/refresh", RefreshRequest(first.refreshToken)).status)
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/refresh", RefreshRequest(renewed.refreshToken)).status)
        }
    }

    @Test
    fun aCodeThatCantBeSentCanBeRequestedAgainRightAway() {
        var down = true
        val sms = FakeSms()
        val flaky = SmsSender { phone, message -> if (down) error("SMS provider is down") else sms.send(phone, message) }
        authTest(sms = flaky) { client ->
            val failed = client.postJson("/customer-auth/request-code", RequestCodeRequest("9847012345"))
            assertEquals(HttpStatusCode.ServiceUnavailable, failed.status, failed.bodyAsText())
            assertTrue("try again" in failed.bodyAsText(), failed.bodyAsText())

            // No 30-second wait: the failed code was discarded.
            down = false
            assertEquals(HttpStatusCode.NoContent, client.postJson("/customer-auth/request-code", RequestCodeRequest("9847012345")).status)
            assertEquals(1, sms.codes.size)
        }
    }

    /** Stands in for Firebase: "valid:<phone>" is a token for that verified number, anything else is refused. */
    private val fakeFirebase = PhoneTokenVerifier { token ->
        token.removePrefix("valid:").takeIf { token.startsWith("valid:") } ?: throw Unauthorized("Your sign-in didn't go through")
    }

    @Test
    fun customerSignsInWithAFirebasePhoneToken() = authTest(phoneTokens = fakeFirebase) { client ->
        client.workshopWithCustomer()
        val response = client.postJson("/customer-auth/firebase", FirebaseSignInRequest("valid:+919847012345"))
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        val session = response.body<CustomerTokenResponse>()
        assertEquals("+919847012345", session.profile.phone)
        assertEquals("Anu", session.profile.name)

        val vehicles = client.get("/customer/vehicles") { bearerAuth(session.accessToken) }.body<List<MyVehicleDto>>()
        assertEquals(listOf("KL07AB1234"), vehicles.map { it.registrationNumber })

        // The session works like an SMS-code one: it can be refreshed.
        val refreshed = client.postJson("/customer-auth/refresh", RefreshRequest(session.refreshToken))
        assertEquals(HttpStatusCode.OK, refreshed.status)
    }

    @Test
    fun aBadFirebaseTokenIsRefused() = authTest(phoneTokens = fakeFirebase) { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/firebase", FirebaseSignInRequest("forged")).status)
        assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/firebase", FirebaseSignInRequest("")).status)
    }

    @Test
    fun firebaseSignInNeedsFirebaseOnTheServer() = authTest { client ->
        val response = client.postJson("/customer-auth/firebase", FirebaseSignInRequest("valid:+919847012345"))
        assertEquals(HttpStatusCode.ServiceUnavailable, response.status)
    }
}
