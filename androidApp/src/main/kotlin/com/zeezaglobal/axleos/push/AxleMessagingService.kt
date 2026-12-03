package com.zeezaglobal.axleos.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** Receives Firebase Cloud Messaging pushes: vehicle status changes and workshop announcements. */
class AxleMessagingService : FirebaseMessagingService() {

    /** Only called while the app is in the foreground (or for data-only messages). */
    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: return
        val body = message.notification?.body ?: message.data["body"].orEmpty()
        val channel = message.notification?.channelId ?: message.data["channel"].orEmpty()
        PushNotifications.show(applicationContext, title, body, channel)
    }

    /**
     * FCM rotated this install's token. It's sent to the server the next time the app opens
     * (the app registers on every launch), so there's nothing to do here without a session.
     */
    override fun onNewToken(token: String) = Unit
}
