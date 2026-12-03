package com.zeezaglobal.axleos.notifications

import com.google.auth.oauth2.GoogleCredentials
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.AndroidConfig
import com.google.firebase.messaging.AndroidNotification
import com.google.firebase.messaging.ApnsConfig
import com.google.firebase.messaging.Aps
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.MessagingErrorCode
import com.google.firebase.messaging.MulticastMessage
import com.google.firebase.messaging.Notification
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import java.io.FileInputStream

/** Android notification channels; the app creates them with the same ids. */
object PushChannels {
    const val VEHICLE_STATUS = "vehicle_status"
    const val ANNOUNCEMENTS = "announcements"
    /** Mechanic app: jobs assigned to you and customers' answers to your quotes. */
    const val JOBS = "jobs"
}

data class PushMessage(
    val title: String,
    val body: String,
    val channel: String,
    /** Extra keys the app can read, e.g. which vehicle a status change is about. */
    val data: Map<String, String> = emptyMap(),
)

/** Delivers push notifications to app installs, identified by their FCM tokens. */
interface PushSender {
    /** Returns the tokens that no longer work (app uninstalled, token rotated), to be forgotten. */
    suspend fun send(tokens: List<String>, message: PushMessage): Set<String>
}

/** Development stand-in when Firebase isn't configured: writes pushes to the server log. */
class LogPushSender : PushSender {
    private val log = LoggerFactory.getLogger(LogPushSender::class.java)

    override suspend fun send(tokens: List<String>, message: PushMessage): Set<String> {
        log.info("[Push not sent: FIREBASE_CREDENTIALS not set] to {} device(s): {} | {}", tokens.size, message.title, message.body)
        return emptySet()
    }
}

/** Sends through Firebase Cloud Messaging, which delivers to Android directly and to iOS via APNs. */
class FcmPushSender(credentialsPath: String) : PushSender {
    private val log = LoggerFactory.getLogger(FcmPushSender::class.java)
    private val messaging: FirebaseMessaging

    init {
        val credentials = FileInputStream(credentialsPath).use { GoogleCredentials.fromStream(it) }
        val options = FirebaseOptions.builder().setCredentials(credentials).build()
        val app = FirebaseApp.getApps().firstOrNull { it.name == APP_NAME } ?: FirebaseApp.initializeApp(options, APP_NAME)
        messaging = FirebaseMessaging.getInstance(app)
        log.info("Push notifications: sending through Firebase Cloud Messaging")
    }

    override suspend fun send(tokens: List<String>, message: PushMessage): Set<String> = withContext(Dispatchers.IO) {
        val stale = mutableSetOf<String>()
        // FCM accepts up to 500 tokens per multicast.
        tokens.chunked(500).forEach { batch ->
            val multicast = MulticastMessage.builder()
                .addAllTokens(batch)
                .setNotification(Notification.builder().setTitle(message.title).setBody(message.body).build())
                .putAllData(message.data + mapOf("title" to message.title, "body" to message.body, "channel" to message.channel))
                .setAndroidConfig(
                    AndroidConfig.builder()
                        .setPriority(AndroidConfig.Priority.HIGH)
                        .setNotification(AndroidNotification.builder().setChannelId(message.channel).build())
                        .build(),
                )
                .setApnsConfig(ApnsConfig.builder().setAps(Aps.builder().setSound("default").build()).build())
                .build()
            val response = messaging.sendEachForMulticast(multicast)
            response.responses.forEachIndexed { i, result ->
                if (result.isSuccessful) return@forEachIndexed
                when (result.exception?.messagingErrorCode) {
                    MessagingErrorCode.UNREGISTERED, MessagingErrorCode.INVALID_ARGUMENT -> stale += batch[i]
                    else -> log.warn("Push to one device failed: {}", result.exception?.message)
                }
            }
        }
        stale
    }

    private companion object {
        const val APP_NAME = "axleos"
    }
}
