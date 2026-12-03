package com.zeezaglobal.axleos.data

import com.zeezaglobal.axleos.api.DevicePlatform
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIApplication
import platform.UIKit.registerForRemoteNotifications
import platform.UserNotifications.UNAuthorizationOptionAlert
import platform.UserNotifications.UNAuthorizationOptionBadge
import platform.UserNotifications.UNAuthorizationOptionSound
import platform.UserNotifications.UNUserNotificationCenter
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Push on iPhone. Firebase itself lives in the Swift app (iOSApp.swift), which:
 * - sets [ENABLED_KEY] when the app was built with the Firebase SDK,
 * - saves the FCM token under [TOKEN_KEY] whenever Firebase hands one out,
 * - posts [RECEIVED_NOTIFICATION] when a push arrives while the app is open.
 */
class IosPushClient : PushClient {

    override val platform = DevicePlatform.IOS

    private val defaults = NSUserDefaults.standardUserDefaults

    private val enabled: Boolean get() = defaults.boolForKey(ENABLED_KEY)

    /** Firebase hands out the token a moment after APNs registers, so wait briefly on first launch. */
    override suspend fun token(): String? {
        if (!enabled) return null
        repeat(20) {
            defaults.stringForKey(TOKEN_KEY)?.let { return it }
            delay(500)
        }
        return null
    }

    override fun requestPermission() {
        if (!enabled) return
        UNUserNotificationCenter.currentNotificationCenter().requestAuthorizationWithOptions(
            UNAuthorizationOptionAlert or UNAuthorizationOptionSound or UNAuthorizationOptionBadge,
        ) { granted, _ ->
            if (granted) dispatch_async(dispatch_get_main_queue()) { UIApplication.sharedApplication.registerForRemoteNotifications() }
        }
    }

    override val received: Flow<Unit> = callbackFlow {
        val observer = NSNotificationCenter.defaultCenter.addObserverForName(
            RECEIVED_NOTIFICATION, null, NSOperationQueue.mainQueue,
        ) { _ -> trySend(Unit) }
        awaitClose { NSNotificationCenter.defaultCenter.removeObserver(observer) }
    }

    companion object {
        const val ENABLED_KEY = "axleos.pushEnabled"
        const val TOKEN_KEY = "axleos.fcmToken"
        const val RECEIVED_NOTIFICATION = "AxleOSPushReceived"
    }
}
