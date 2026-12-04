package com.zeezaglobal.axleos

import com.zeezaglobal.axleos.api.BranchDto
import com.zeezaglobal.axleos.api.CreateBranchRequest
import com.zeezaglobal.axleos.api.CreateUserRequest
import com.zeezaglobal.axleos.api.LoginRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.config.AppConfig
import com.zeezaglobal.axleos.config.BootstrapAdmin
import com.zeezaglobal.axleos.config.DatabaseConfig
import com.zeezaglobal.axleos.config.JwtConfig
import com.zeezaglobal.axleos.api.CustomerSignUpRequest
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.VerifyEmailRequest
import com.zeezaglobal.axleos.customerapp.EmailSender
import com.zeezaglobal.axleos.customerapp.GoogleTokenVerifier
import com.zeezaglobal.axleos.customerapp.LogEmailSender
import com.zeezaglobal.axleos.customerapp.LogSmsSender
import com.zeezaglobal.axleos.customerapp.NoGoogleSignIn
import com.zeezaglobal.axleos.customerapp.PhoneTokenVerifier
import com.zeezaglobal.axleos.customerapp.SmsMessage
import com.zeezaglobal.axleos.customerapp.SmsSender
import com.zeezaglobal.axleos.notifications.LogPushSender
import com.zeezaglobal.axleos.notifications.PushSender
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.testing.ApplicationTestBuilder
import io.ktor.server.testing.testApplication
import java.util.UUID
import kotlin.test.assertEquals

const val ADMIN_EMAIL = "admin@test.local"
const val ADMIN_PASSWORD = "admin-password-123"
const val PASSWORD = "password-123"

fun testConfig(loginAttemptsPerMinute: Int = 1_000) = AppConfig(
    jwt = JwtConfig(secret = "test-secret-that-is-at-least-32-characters", issuer = "axleos", audience = "axleos"),
    // A fresh in-memory database per test.
    database = DatabaseConfig(
        url = "jdbc:h2:mem:${UUID.randomUUID()};DB_CLOSE_DELAY=-1;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
        user = "sa",
        password = "",
    ),
    bootstrapAdmin = BootstrapAdmin(email = ADMIN_EMAIL, password = ADMIN_PASSWORD),
    loginAttemptsPerMinute = loginAttemptsPerMinute,
    bcryptCost = 4,
    mediaDir = kotlin.io.path.createTempDirectory("axleos-media").toString(),
    publicWebUrl = "https://app.test",
    maxVideoBytes = 1024 * 1024,
)

/** Runs [block] against the real app module with a JSON client. */
fun authTest(
    config: AppConfig = testConfig(),
    email: EmailSender = LogEmailSender(),
    sms: SmsSender = LogSmsSender(),
    google: GoogleTokenVerifier = NoGoogleSignIn,
    push: PushSender = LogPushSender(),
    phoneTokens: PhoneTokenVerifier = PhoneTokenVerifier.NotConfigured,
    block: suspend ApplicationTestBuilder.(HttpClient) -> Unit,
) = testApplication {
    application { module(config, email, sms, google, push, phoneTokens) }
    val client = createClient { install(ContentNegotiation) { json(AppJson) } }
    block(client)
}

suspend fun HttpClient.loginRaw(email: String, password: String): HttpResponse = post("/auth/login") {
    contentType(ContentType.Application.Json)
    setBody(LoginRequest(email, password))
}

suspend fun HttpClient.login(email: String, password: String = PASSWORD): TokenResponse {
    val response = loginRaw(email, password)
    assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
    return response.body()
}

suspend fun HttpClient.adminToken(): String = login(ADMIN_EMAIL, ADMIN_PASSWORD).accessToken

suspend fun HttpClient.createBranch(token: String, name: String): BranchDto {
    val response = post("/branches") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(CreateBranchRequest(name))
    }
    assertEquals(HttpStatusCode.Created, response.status, response.bodyAsText())
    return response.body()
}

suspend fun HttpClient.createUserRaw(
    token: String,
    email: String,
    role: Role,
    branchIds: List<String>,
): HttpResponse = post("/users") {
    bearerAuth(token)
    contentType(ContentType.Application.Json)
    setBody(CreateUserRequest(email = email, name = email.substringBefore("@"), password = PASSWORD, role = role, branchIds = branchIds))
}

suspend fun HttpClient.createUser(token: String, email: String, role: Role, branchIds: List<String>): UserDto {
    val response = createUserRaw(token, email, role, branchIds)
    assertEquals(HttpStatusCode.Created, response.status, response.bodyAsText())
    return response.body()
}

/** Keeps every text (WhatsApp/SMS), and the last code sent to each phone. */
class FakeSms : SmsSender {
    val codes = mutableMapOf<String, String>()
    val messages = mutableListOf<Pair<String, String>>()
    override suspend fun send(phone: String, message: SmsMessage) {
        messages += phone to message.text
        if (message is SmsMessage.LoginCode) codes[phone] = message.code
    }
}

/** Keeps every email, and the last code sent to each address. */
class FakeEmail : EmailSender {
    val codes = mutableMapOf<String, String>()
    val messages = mutableListOf<Triple<String, String, String>>()
    override suspend fun send(to: String, subject: String, body: String) {
        messages += Triple(to, subject, body)
        Regex("""^(\d{6})$""", RegexOption.MULTILINE).find(body)?.let { codes[to] = it.groupValues[1] }
    }
}

private suspend inline fun <reified T> HttpClient.postBody(path: String, body: T): HttpResponse = post(path) {
    contentType(ContentType.Application.Json)
    setBody(body)
}

/** Signs a customer up with [email] and confirms it with the emailed code. */
suspend fun HttpClient.signUpCustomer(mail: FakeEmail, email: String, name: String = "Anu"): CustomerTokenResponse {
    val signUp = postBody("/customer-auth/signup", CustomerSignUpRequest(name, email, PASSWORD))
    assertEquals(HttpStatusCode.NoContent, signUp.status, signUp.bodyAsText())
    val code = mail.codes.getValue(email.trim().lowercase())
    val response = postBody("/customer-auth/verify-email", VerifyEmailRequest(email, code))
    assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
    return response.body()
}
