package com.zeezaglobal.axleos.data

import com.zeezaglobal.axleos.api.AppointmentDto
import com.zeezaglobal.axleos.api.BookAppointmentRequest
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.QuoteResponseRequest
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Signs the customer in (email and password, Google, or their phone number), keeps them signed in, and loads their vehicles. */
class CustomerSession(
    private val api: CustomerApi,
    private val tokenStore: TokenStore,
) {
    private var tokens: CustomerTokenResponse? = null
    private val refreshLock = Mutex()

    suspend fun googleEnabled(): Boolean = api.googleEnabled()

    suspend fun signUp(name: String, email: String, password: String) = api.signUp(name.trim(), email.trim(), password)

    suspend fun verifyEmail(email: String, code: String): CustomerProfile = start(api.verifyEmail(email.trim(), code.trim()))

    suspend fun resendCode(email: String) = api.resendCode(email.trim())

    suspend fun login(email: String, password: String): CustomerProfile = start(api.login(email.trim(), password))

    suspend fun signInWithGoogle(idToken: String): CustomerProfile = start(api.google(idToken))

    suspend fun forgotPassword(email: String) = api.forgotPassword(email.trim())

    suspend fun resetPassword(email: String, code: String, newPassword: String): CustomerProfile =
        start(api.resetPassword(email.trim(), code.trim(), newPassword))

    /** Texts a sign-in code to [phone] (international format). */
    suspend fun requestCode(phone: String) = api.requestCode(phone.trim())

    suspend fun verify(phone: String, code: String): CustomerProfile = start(api.verify(phone.trim(), code.trim()))

    /** After Firebase Phone Auth verified the number: [idToken] proves it to the server. */
    suspend fun signInWithFirebase(idToken: String): CustomerProfile = start(api.firebaseSignIn(idToken))

    /** Signs back in with the saved refresh token, or returns null if there isn't a valid one. */
    suspend fun restore(): CustomerProfile? {
        val saved = tokenStore.loadRefreshToken() ?: return null
        return try {
            start(api.refresh(saved))
        } catch (e: ApiException) {
            // Expired, revoked or reused: forget it and ask them to sign in again.
            tokenStore.saveRefreshToken(null)
            null
        }
    }

    suspend fun profile(): CustomerProfile = authorized { api.profile(it) }

    suspend fun vehicles(): List<MyVehicleDto> = authorized { api.vehicles(it) }

    suspend fun jobs(): List<CustomerJobView> = authorized { api.jobs(it) }

    suspend fun respondToQuote(jobId: String, accept: Boolean, comment: String): CustomerJobView =
        authorized { api.respondToQuote(it, jobId, QuoteResponseRequest(accept, comment)) }

    suspend fun notifications(): List<CustomerNotificationDto> = authorized { api.notifications(it) }

    suspend fun appointments(): List<AppointmentDto> = authorized { api.appointments(it) }

    suspend fun bookAppointment(request: BookAppointmentRequest): AppointmentDto = authorized { api.bookAppointment(it, request) }

    suspend fun cancelAppointment(id: String): AppointmentDto = authorized { api.cancelAppointment(it, id) }

    suspend fun markNotificationsRead() = authorized { api.markNotificationsRead(it) }

    /** Sends this phone's push token so the customer's notifications reach it. */
    suspend fun registerPush(request: RegisterDeviceRequest) = authorized { api.registerDevice(it, request) }

    /**
     * Signs out. [pushToken] is detached from the customer first, so a shared or handed-on
     * phone stops getting their notifications.
     */
    suspend fun logout(pushToken: String? = null) {
        if (pushToken != null && tokens != null) runCatching { authorized { api.unregisterDevice(it, pushToken) } }
        val refreshToken = tokens?.refreshToken ?: tokenStore.loadRefreshToken()
        tokens = null
        tokenStore.saveRefreshToken(null)
        // Best effort: even if the server can't be reached, the phone forgets the session.
        refreshToken?.let { runCatching { api.logout(it) } }
    }

    fun close() = api.close()

    /** Runs [call] with the access token, renewing it once on a 401 (they last 15 minutes). */
    private suspend fun <T> authorized(call: suspend (accessToken: String) -> T): T {
        val current = tokens ?: throw SessionExpiredException()
        return try {
            call(current.accessToken)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            call(refreshAfter(current).accessToken)
        }
    }

    /**
     * Refresh tokens work only once, so concurrent calls must not each refresh: the server would
     * see the second use as theft and end every session. Only the first caller refreshes.
     */
    private suspend fun refreshAfter(stale: CustomerTokenResponse): CustomerTokenResponse = refreshLock.withLock {
        val latest = tokens ?: throw SessionExpiredException()
        if (latest.accessToken != stale.accessToken) return@withLock latest
        val fresh = try {
            api.refresh(latest.refreshToken)
        } catch (e: ApiException) {
            if (e.status != 401) throw e
            tokens = null
            tokenStore.saveRefreshToken(null)
            throw SessionExpiredException()
        }
        tokens = fresh
        tokenStore.saveRefreshToken(fresh.refreshToken)
        fresh
    }

    private fun start(response: CustomerTokenResponse): CustomerProfile {
        tokens = response
        tokenStore.saveRefreshToken(response.refreshToken)
        return response.profile
    }
}
