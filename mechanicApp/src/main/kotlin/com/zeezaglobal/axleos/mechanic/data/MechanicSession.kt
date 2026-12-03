package com.zeezaglobal.axleos.mechanic.data

import android.content.Context
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UserDto
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

/** Keeps the mechanic signed in: the refresh token is saved privately, the access token in memory. */
class MechanicSession(private val api: MechanicApi, context: Context) {
    private val file = File(context.noBackupFilesDir, "mechanic_refresh_token")
    private var tokens: TokenResponse? = null
    private val refreshLock = Mutex()

    val user: UserDto? get() = tokens?.user

    suspend fun login(email: String, password: String): UserDto = start(api.login(email, password))

    /** Signs back in with the saved token, or returns null. */
    suspend fun restore(): UserDto? {
        val saved = file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() } ?: return null
        return try {
            start(api.refresh(saved))
        } catch (e: ApiException) {
            save(null)
            null
        }
    }

    suspend fun logout() {
        val refreshToken = tokens?.refreshToken
        tokens = null
        save(null)
        refreshToken?.let { runCatching { api.logout(it) } }
    }

    /** Runs [call] with the access token, renewing it once on a 401 (they last 15 minutes). */
    suspend fun <T> authorized(call: suspend (accessToken: String) -> T): T {
        val current = tokens ?: throw SessionExpiredException()
        return try {
            call(current.accessToken)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            call(refreshAfter(current).accessToken)
        }
    }

    /** Refresh tokens work once: concurrent callers wait for the first refresh instead of repeating it. */
    private suspend fun refreshAfter(stale: TokenResponse): TokenResponse = refreshLock.withLock {
        val latest = tokens ?: throw SessionExpiredException()
        if (latest.accessToken != stale.accessToken) return@withLock latest
        val fresh = try {
            api.refresh(latest.refreshToken)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            tokens = null
            save(null)
            throw SessionExpiredException()
        }
        tokens = fresh
        save(fresh.refreshToken)
        fresh
    }

    private fun start(response: TokenResponse): UserDto {
        tokens = response
        save(response.refreshToken)
        return response.user
    }

    private fun save(token: String?) {
        if (token == null) file.delete() else file.writeText(token)
    }
}
