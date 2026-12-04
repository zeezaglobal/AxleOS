package com.zeezaglobal.axleos.data

import com.zeezaglobal.axleos.api.AppointmentDto
import com.zeezaglobal.axleos.api.BookAppointmentRequest
import com.zeezaglobal.axleos.api.CustomerAuthOptions
import com.zeezaglobal.axleos.api.FirebaseSignInRequest
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.CustomerLoginRequest
import com.zeezaglobal.axleos.api.CustomerSignUpRequest
import com.zeezaglobal.axleos.api.EmailRequest
import com.zeezaglobal.axleos.api.GoogleSignInRequest
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.ErrorResponse
import com.zeezaglobal.axleos.api.LogoutRequest
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.QuoteResponseRequest
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.api.ResetCustomerPasswordRequest
import com.zeezaglobal.axleos.api.UnregisterDeviceRequest
import com.zeezaglobal.axleos.api.VerifyEmailRequest
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json

/**
 * An error the server answered with, e.g. wrong code (401) or asking again too soon (429).
 * [code] is the server's error code, e.g. "email_not_verified".
 */
class ApiException(val status: Int, override val message: String, val code: String = "") : Exception(message)

/** The saved sign-in can't be renewed (expired, revoked or signed out elsewhere). */
class SessionExpiredException : Exception("Your session ended. Sign in again.")

/** A message to show the user for a failed call. */
fun userMessage(e: Exception, serverUrl: String): String = when (e) {
    is ApiException -> e.message
    is SessionExpiredException -> e.message!!
    is PhoneVerificationException -> e.message!!
    else -> "Can't reach AxleOS at $serverUrl. Check your connection and try again."
}

/** The customer app's calls to the AxleOS server. */
class CustomerApi(private val baseUrl: String) {

    // No engine named: Android picks up OkHttp from the classpath.
    private val client = HttpClient {
        expectSuccess = false
        install(ContentNegotiation) {
            json(Json { ignoreUnknownKeys = true; explicitNulls = false })
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            requestTimeoutMillis = 20_000
        }
    }

    /** Which sign-in methods the server offers. Google is off if the server isn't set up for it. */
    suspend fun googleEnabled(): Boolean = runCatching {
        client.get("$baseUrl/customer-auth/options").body<CustomerAuthOptions>().google
    }.getOrDefault(false)

    /** Emails a code to confirm the address. */
    suspend fun signUp(name: String, email: String, password: String) {
        post("/customer-auth/signup", CustomerSignUpRequest(name, email, password)).bodyOrThrow<Unit>()
    }

    suspend fun verifyEmail(email: String, code: String): CustomerTokenResponse =
        post("/customer-auth/verify-email", VerifyEmailRequest(email, code)).bodyOrThrow()

    suspend fun resendCode(email: String) {
        post("/customer-auth/resend-code", EmailRequest(email)).bodyOrThrow<Unit>()
    }

    /** Throws ApiException with code "email_not_verified" until the address is confirmed. */
    suspend fun login(email: String, password: String): CustomerTokenResponse =
        post("/customer-auth/login", CustomerLoginRequest(email, password)).bodyOrThrow()

    suspend fun google(idToken: String): CustomerTokenResponse =
        post("/customer-auth/google", GoogleSignInRequest(idToken)).bodyOrThrow()

    suspend fun forgotPassword(email: String) {
        post("/customer-auth/forgot-password", EmailRequest(email)).bodyOrThrow<Unit>()
    }

    suspend fun resetPassword(email: String, code: String, newPassword: String): CustomerTokenResponse =
        post("/customer-auth/reset-password", ResetCustomerPasswordRequest(email, code, newPassword)).bodyOrThrow()

    /** Texts a sign-in code to this number (WhatsApp, else SMS). */
    suspend fun requestCode(phone: String) {
        post("/customer-auth/request-code", RequestCodeRequest(phone)).bodyOrThrow<Unit>()
    }

    suspend fun verify(phone: String, code: String): CustomerTokenResponse =
        post("/customer-auth/verify", VerifyCodeRequest(phone, code)).bodyOrThrow()

    suspend fun firebaseSignIn(idToken: String): CustomerTokenResponse =
        post("/customer-auth/firebase", FirebaseSignInRequest(idToken)).bodyOrThrow()

    suspend fun refresh(refreshToken: String): CustomerTokenResponse =
        post("/customer-auth/refresh", RefreshRequest(refreshToken)).bodyOrThrow()

    suspend fun logout(refreshToken: String) {
        post("/customer-auth/logout", LogoutRequest(refreshToken))
    }

    suspend fun profile(accessToken: String): CustomerProfile = get("/customer/me", accessToken)

    suspend fun vehicles(accessToken: String): List<MyVehicleDto> = get("/customer/vehicles", accessToken)

    suspend fun registerDevice(accessToken: String, request: RegisterDeviceRequest) {
        post("/customer/devices", request, accessToken).bodyOrThrow<Unit>()
    }

    suspend fun unregisterDevice(accessToken: String, token: String) {
        post("/customer/devices/remove", UnregisterDeviceRequest(token), accessToken).bodyOrThrow<Unit>()
    }

    suspend fun jobs(accessToken: String): List<CustomerJobView> = get("/customer/jobs", accessToken)

    suspend fun respondToQuote(accessToken: String, jobId: String, request: QuoteResponseRequest): CustomerJobView =
        post("/customer/jobs/$jobId/quote", request, accessToken).bodyOrThrow()

    suspend fun notifications(accessToken: String): List<CustomerNotificationDto> = get("/customer/notifications", accessToken)

    suspend fun markNotificationsRead(accessToken: String) {
        client.post("$baseUrl/customer/notifications/read") { bearerAuth(accessToken) }.bodyOrThrow<Unit>()
    }

    suspend fun appointments(accessToken: String): List<AppointmentDto> = get("/customer/appointments", accessToken)

    suspend fun bookAppointment(accessToken: String, request: BookAppointmentRequest): AppointmentDto =
        post("/customer/appointments", request, accessToken).bodyOrThrow()

    suspend fun cancelAppointment(accessToken: String, id: String): AppointmentDto =
        client.post("$baseUrl/customer/appointments/$id/cancel") { bearerAuth(accessToken) }.bodyOrThrow()

    fun close() = client.close()

    private suspend inline fun <reified T> get(path: String, accessToken: String): T =
        client.get("$baseUrl$path") { bearerAuth(accessToken) }.bodyOrThrow()

    private suspend inline fun <reified T> post(path: String, body: T, accessToken: String? = null): HttpResponse =
        client.post("$baseUrl$path") {
            accessToken?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend inline fun <reified T> HttpResponse.bodyOrThrow(): T {
        if (status.isSuccess()) return if (T::class == Unit::class) Unit as T else body()
        val error = runCatching { body<ErrorResponse>() }.getOrNull()
        val message = error?.message
            ?: if (status.value == 429) "Too many attempts. Wait a minute and try again." else "Request failed (${status.value})"
        throw ApiException(status.value, message, error?.error.orEmpty())
    }
}
