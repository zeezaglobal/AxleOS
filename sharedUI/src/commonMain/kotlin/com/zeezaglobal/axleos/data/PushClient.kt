package com.zeezaglobal.axleos.data

import com.zeezaglobal.axleos.api.DevicePlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/**
 * This phone's push notification setup (Firebase Cloud Messaging), supplied by the Android and iOS apps.
 * The app sends [token] to the server after sign-in so the workshop's updates reach this phone.
 */
interface PushClient {
    val platform: DevicePlatform

    /** This install's FCM token, or null when push isn't set up (e.g. no Firebase config in the build). */
    suspend fun token(): String?

    /** Asks the user to allow notifications, if the OS needs that and they haven't answered yet. */
    fun requestPermission() {}

    /** Fires when a push arrives while the app is open, so the screen can refresh. */
    val received: Flow<Unit> get() = emptyFlow()
}

/** For previews and builds without push. */
object NoPushClient : PushClient {
    override val platform = DevicePlatform.ANDROID
    override suspend fun token(): String? = null
}
