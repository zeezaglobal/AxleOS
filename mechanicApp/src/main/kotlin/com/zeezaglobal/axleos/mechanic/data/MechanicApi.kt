package com.zeezaglobal.axleos.mechanic.data

import com.zeezaglobal.axleos.api.DevicePlatform
import com.zeezaglobal.axleos.api.ErrorResponse
import com.zeezaglobal.axleos.api.JobDto
import com.zeezaglobal.axleos.api.JobVideoDto
import com.zeezaglobal.axleos.api.LoginRequest
import com.zeezaglobal.axleos.api.LogoutRequest
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.api.SendQuoteRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UnregisterDeviceRequest
import com.zeezaglobal.axleos.api.VideoKind
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.onUpload
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.content.OutgoingContent
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.serialization.json.Json

/** An error the server answered with, e.g. a wrong password (401) or a step done out of order (409). */
class ApiException(val status: Int, override val message: String) : Exception(message)

/** The saved sign-in can't be renewed (expired, revoked, or the account was deactivated). */
class SessionExpiredException : Exception("Your session ended. Sign in again.")

fun userMessage(e: Exception, serverUrl: String): String = when (e) {
    is ApiException -> e.message
    is SessionExpiredException -> e.message!!
    else -> "Can't reach AxleOS at $serverUrl. Check your connection and try again."
}

/** A recording to upload: its size and a way to open it (from the camera app's file). */
class VideoSource(val sizeBytes: Long, val contentType: String, val open: () -> ByteReadChannel)

/** The mechanic app's calls to the AxleOS server. */
class MechanicApi(val baseUrl: String) {

    private val client = HttpClient(OkHttp) {
        expectSuccess = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true; explicitNulls = false }) }
        // No overall request limit: a video upload on a slow connection can take minutes.
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 60_000
        }
    }

    suspend fun login(email: String, password: String): TokenResponse =
        postJson("/auth/login", LoginRequest(email.trim(), password)).bodyOrThrow()

    suspend fun refresh(refreshToken: String): TokenResponse =
        postJson("/auth/refresh", RefreshRequest(refreshToken)).bodyOrThrow()

    suspend fun logout(refreshToken: String) {
        postJson("/auth/logout", LogoutRequest(refreshToken))
    }

    suspend fun jobs(token: String): List<JobDto> = client.get("$baseUrl/mechanic/jobs") { bearerAuth(token) }.bodyOrThrow()

    suspend fun job(token: String, id: String): JobDto = client.get("$baseUrl/mechanic/jobs/$id") { bearerAuth(token) }.bodyOrThrow()

    /** Streams the video from disk; [progress] gets 0..1 as it goes. */
    suspend fun upload(token: String, jobId: String, kind: VideoKind, video: VideoSource, progress: (Float) -> Unit): JobVideoDto =
        client.post("$baseUrl/mechanic/jobs/$jobId/videos?kind=${kind.name}") {
            bearerAuth(token)
            setBody(object : OutgoingContent.ReadChannelContent() {
                override val contentLength = video.sizeBytes
                override val contentType = ContentType.parse(video.contentType)
                override fun readFrom() = video.open()
            })
            onUpload { sent, total -> if ((total ?: 0) > 0) progress(sent.toFloat() / total!!) }
        }.bodyOrThrow()

    suspend fun introduce(token: String, jobId: String): JobDto = action(token, jobId, "introduce")

    suspend fun sendQuote(token: String, jobId: String, request: SendQuoteRequest): JobDto =
        postJson("/mechanic/jobs/$jobId/quote", request, token).bodyOrThrow()

    suspend fun complete(token: String, jobId: String): JobDto = action(token, jobId, "complete")

    suspend fun registerDevice(token: String, fcmToken: String) {
        postJson("/staff/devices", RegisterDeviceRequest(fcmToken, DevicePlatform.ANDROID), token).bodyOrThrow<Unit>()
    }

    suspend fun unregisterDevice(token: String, fcmToken: String) {
        postJson("/staff/devices/remove", UnregisterDeviceRequest(fcmToken), token).bodyOrThrow<Unit>()
    }

    fun close() = client.close()

    private suspend fun action(token: String, jobId: String, step: String): JobDto =
        client.post("$baseUrl/mechanic/jobs/$jobId/$step") { bearerAuth(token) }.bodyOrThrow()

    private suspend inline fun <reified T> postJson(path: String, body: T, token: String? = null): HttpResponse =
        client.post("$baseUrl$path") {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend inline fun <reified T> HttpResponse.bodyOrThrow(): T {
        if (status.isSuccess()) return if (T::class == Unit::class) Unit as T else body()
        val message = runCatching { body<ErrorResponse>().message }.getOrNull() ?: "Request failed (${status.value})"
        throw ApiException(status.value, message)
    }
}
