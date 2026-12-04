package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.FakeEmail
import com.zeezaglobal.axleos.FakeSms
import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.CustomerLoginRequest
import com.zeezaglobal.axleos.api.CustomerSignUpRequest
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.EmailRequest
import com.zeezaglobal.axleos.api.FirebaseSignInRequest
import com.zeezaglobal.axleos.api.GoogleSignInRequest
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.ResetCustomerPasswordRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.api.VerifyEmailRequest
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.plugins.Unauthorized
import com.zeezaglobal.axleos.signUpCustomer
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

/** Accepts "google:<subject>:<email>:<name>" as a token, so tests don't need Google. */
private object FakeGoogle : GoogleTokenVerifier {
    override suspend fun verify(idToken: String): GoogleIdentity? {
        val parts = idToken.split(":")
        if (parts.size != 4 || parts[0] != "google") return null
        return GoogleIdentity(subject = parts[1], email = parts[2], name = parts[3])
    }
}

class CustomerAppTest {

    private suspend inline fun <reified T> HttpClient.postJson(path: String, body: T, token: String? = null): HttpResponse =
        post(path) {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    /** A workshop owner who has recorded customer Anu (anu@mail.test) with one car. */
    private suspend fun HttpClient.workshopWithCustomer(): TokenResponse {
        val owner = postJson("/auth/register", RegisterRequest("Owner", "owner@a.test", PASSWORD, "Axle Motors")).body<TokenResponse>()
        val branchId = owner.user.branchIds.single()
        val created = postJson("/customers", CreateCustomerRequest(branchId, "Anu", "98470 12345", "Anu@Mail.test"), owner.accessToken)
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        assertEquals("anu@mail.test", created.body<CustomerDto>().email)
        val car = postJson("/vehicles", CreateVehicleRequest(created.body<CustomerDto>().id, "KL07AB1234", "Maruti", "Swift", 2019), owner.accessToken)
        assertEquals(HttpStatusCode.Created, car.status, car.bodyAsText())
        return owner
    }

    private suspend fun HttpClient.vehicles(token: String) = get("/customer/vehicles") { bearerAuth(token) }.body<List<MyVehicleDto>>()

    @Test
    fun customerSignsUpConfirmsTheirEmailAndSeesOnlyTheirVehicles() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            client.workshopWithCustomer()
            // Typed differently from how the workshop entered it; both mean the same address.
            val session = client.signUpCustomer(mail, " ANU@mail.test", name = "Anu K")
            assertEquals("anu@mail.test", session.profile.email)
            assertEquals("Anu K", session.profile.name)
            assertEquals(listOf("Axle Motors"), session.profile.workshops)
            assertEquals(listOf("KL07AB1234"), client.vehicles(session.accessToken).map { it.registrationNumber })
            assertEquals("Axle Motors", client.vehicles(session.accessToken).single().workshopName)

            // Signing in later with the password.
            val login = client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", PASSWORD))
            assertEquals(HttpStatusCode.OK, login.status, login.bodyAsText())
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", "wrong-password")).status)
            // The address is taken now.
            assertEquals(HttpStatusCode.Conflict, client.postJson("/customer-auth/signup", CustomerSignUpRequest("X", "anu@mail.test", PASSWORD)).status)

            // Someone else's email sees nothing.
            val stranger = client.signUpCustomer(mail, "someone@mail.test", name = "Someone")
            assertEquals(emptyList(), client.vehicles(stranger.accessToken))
        }
    }

    @Test
    fun anUnconfirmedAccountCantSignIn() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            assertEquals(HttpStatusCode.NoContent, client.postJson("/customer-auth/signup", CustomerSignUpRequest("Anu", "anu@mail.test", PASSWORD)).status)
            val login = client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", PASSWORD))
            assertEquals(HttpStatusCode.Forbidden, login.status)
            assertTrue("email_not_verified" in login.bodyAsText(), login.bodyAsText())
            // Weak passwords and bad addresses are refused up front.
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer-auth/signup", CustomerSignUpRequest("Anu", "anu@mail.test", "123")).status)
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer-auth/signup", CustomerSignUpRequest("Anu", "not-an-email", PASSWORD)).status)
            // A resend straight away is refused; the first code still works.
            assertEquals(HttpStatusCode.TooManyRequests, client.postJson("/customer-auth/resend-code", EmailRequest("anu@mail.test")).status)
            val confirmed = client.postJson("/customer-auth/verify-email", VerifyEmailRequest("anu@mail.test", mail.codes.getValue("anu@mail.test")))
            assertEquals(HttpStatusCode.OK, confirmed.status, confirmed.bodyAsText())
            assertEquals(HttpStatusCode.OK, client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", PASSWORD)).status)
        }
    }

    @Test
    fun customerAndStaffTokensDontCross() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            val owner = client.workshopWithCustomer()
            val customer = client.signUpCustomer(mail, "anu@mail.test")
            assertEquals(HttpStatusCode.Unauthorized, client.get("/customers") { bearerAuth(customer.accessToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me") { bearerAuth(customer.accessToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/customer/vehicles") { bearerAuth(owner.accessToken) }.status)
            assertEquals(HttpStatusCode.Unauthorized, client.get("/customer/me").status)
        }
    }

    @Test
    fun wrongCodesFailAndTooManyGuessesKillTheCode() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            client.postJson("/customer-auth/signup", CustomerSignUpRequest("Anu", "anu@mail.test", PASSWORD))
            val code = mail.codes.getValue("anu@mail.test")
            val wrong = if (code == "000000") "111111" else "000000"
            repeat(CustomerAppService.MAX_ATTEMPTS) {
                assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/verify-email", VerifyEmailRequest("anu@mail.test", wrong)).status)
            }
            // The right code no longer works after five wrong guesses.
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/verify-email", VerifyEmailRequest("anu@mail.test", code)).status)
        }
    }

    @Test
    fun resettingThePasswordEndsOtherSessions() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            val first = client.signUpCustomer(mail, "anu@mail.test")
            // Unknown addresses get the same answer, so it doesn't reveal who has an account.
            assertEquals(HttpStatusCode.NoContent, client.postJson("/customer-auth/forgot-password", EmailRequest("nobody@mail.test")).status)
            assertEquals(HttpStatusCode.NoContent, client.postJson("/customer-auth/forgot-password", EmailRequest("anu@mail.test")).status)
            val code = mail.codes.getValue("anu@mail.test")
            val reset = client.postJson("/customer-auth/reset-password", ResetCustomerPasswordRequest("anu@mail.test", code, "new-password-456"))
            assertEquals(HttpStatusCode.OK, reset.status, reset.bodyAsText())
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/refresh", RefreshRequest(first.refreshToken)).status)
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", PASSWORD)).status)
            assertEquals(HttpStatusCode.OK, client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", "new-password-456")).status)
        }
    }

    @Test
    fun googleSignInCreatesOrLinksTheAccount() {
        val mail = FakeEmail()
        authTest(email = mail, google = FakeGoogle) { client ->
            client.workshopWithCustomer()
            assertTrue("true" in client.get("/customer-auth/options").bodyAsText())
            // Someone signed up with Anu's address but never confirmed it: Google proves it's Anu's.
            client.postJson("/customer-auth/signup", CustomerSignUpRequest("Not Anu", "anu@mail.test", PASSWORD))
            val google = client.postJson("/customer-auth/google", GoogleSignInRequest("google:sub-1:anu@mail.test:Anu"))
            assertEquals(HttpStatusCode.OK, google.status, google.bodyAsText())
            val session = google.body<CustomerTokenResponse>()
            assertEquals(listOf("KL07AB1234"), client.vehicles(session.accessToken).map { it.registrationNumber })
            // That unconfirmed password was dropped.
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/login", CustomerLoginRequest("anu@mail.test", PASSWORD)).status)

            // A new Google user gets a new account; a bad token is refused.
            val fresh = client.postJson("/customer-auth/google", GoogleSignInRequest("google:sub-2:new@mail.test:New Person")).body<CustomerTokenResponse>()
            assertEquals("New Person", fresh.profile.name)
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/google", GoogleSignInRequest("forged")).status)
        }
    }

    @Test
    fun googleSignInIsOffUnlessConfigured() = authTest { client ->
        assertTrue("false" in client.get("/customer-auth/options").bodyAsText())
        assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer-auth/google", GoogleSignInRequest("google:sub-1:anu@mail.test:Anu")).status)
    }

    @Test
    fun refreshTokensRotateAndReuseEndsSessions() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            val first = client.signUpCustomer(mail, "anu@mail.test")
            val second = client.postJson("/customer-auth/refresh", RefreshRequest(first.refreshToken))
            assertEquals(HttpStatusCode.OK, second.status)
            val renewed = second.body<CustomerTokenResponse>()
            assertTrue(renewed.refreshToken != first.refreshToken)
            // Replaying the old token looks like theft: it fails and the new one stops working too.
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/refresh", RefreshRequest(first.refreshToken)).status)
            assertEquals(HttpStatusCode.Unauthorized, client.postJson("/customer-auth/refresh", RefreshRequest(renewed.refreshToken)).status)
        }
    }

    // ---- Phone ----

    private suspend fun HttpClient.signInByPhone(sms: FakeSms, phone: String): CustomerTokenResponse {
        assertEquals(HttpStatusCode.NoContent, postJson("/customer-auth/request-code", RequestCodeRequest(phone)).status)
        val response = postJson("/customer-auth/verify", VerifyCodeRequest(phone, sms.codes.values.last()))
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        return response.body()
    }

    @Test
    fun customerSignsInByPhoneOrEmailAndSeesTheSameVehicles() {
        val sms = FakeSms()
        val mail = FakeEmail()
        authTest(email = mail, sms = sms) { client ->
            client.workshopWithCustomer()
            // Typed differently from how the workshop entered it; both mean the same number.
            val byPhone = client.signInByPhone(sms, "+91 9847012345")
            assertEquals("+919847012345", byPhone.profile.phone)
            assertEquals("", byPhone.profile.email)
            assertEquals("Anu", byPhone.profile.name)
            assertEquals(listOf("KL07AB1234"), client.vehicles(byPhone.accessToken).map { it.registrationNumber })

            val byEmail = client.signUpCustomer(mail, "anu@mail.test")
            assertEquals(listOf("KL07AB1234"), client.vehicles(byEmail.accessToken).map { it.registrationNumber })

            // Someone else's number sees nothing.
            val stranger = client.signInByPhone(sms, "9000000000")
            assertEquals(emptyList(), client.vehicles(stranger.accessToken))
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

            // No waiting out the resend limit: the failed code was discarded.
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
        assertEquals(listOf("KL07AB1234"), client.vehicles(session.accessToken).map { it.registrationNumber })

        // The session works like any other: it can be refreshed.
        assertEquals(HttpStatusCode.OK, client.postJson("/customer-auth/refresh", RefreshRequest(session.refreshToken)).status)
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
