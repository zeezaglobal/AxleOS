package com.zeezaglobal.axleos.mechanic.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.zeezaglobal.axleos.mechanic.MainActivity
import com.zeezaglobal.axleos.mechanic.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/** Push for mechanics: new jobs and customers' answers to quotes. Uses the application context only. */
class MechanicPush(context: Context) {
    private val context = context.applicationContext

    val received: SharedFlow<Unit> get() = incoming.asSharedFlow()

    private val firebaseReady: Boolean get() = FirebaseApp.getApps(context).isNotEmpty()

    /** This install's FCM token, or null when the build has no google-services.json. */
    suspend fun token(): String? {
        if (!firebaseReady) {
            Log.i(TAG, "Push off: this build has no mechanicApp/google-services.json")
            return null
        }
        return suspendCancellableCoroutine { continuation ->
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                continuation.resume(if (task.isSuccessful) task.result else null)
            }
        }
    }

    fun requestPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && firebaseReady && !canNotify(context)) {
            permissionLauncher?.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        private const val TAG = "AxleMechanicPush"
        const val CHANNEL = "jobs"
        private val incoming = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        private var permissionLauncher: ActivityResultLauncher<String>? = null

        /** Call in the activity's onCreate. */
        fun attach(activity: ComponentActivity) {
            createChannel(activity)
            val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
            permissionLauncher = launcher
            activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    if (permissionLauncher === launcher) permissionLauncher = null
                }
            })
        }

        fun createChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            context.getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Jobs", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "New jobs, and customers' answers to your quotes"
                },
            )
        }

        private fun canNotify(context: Context) =
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

        /** In the foreground FCM doesn't show pushes itself, so the app does. */
        fun show(context: Context, title: String, body: String) {
            incoming.tryEmit(Unit)
            if (!canNotify(context)) return
            createChannel(context)
            val open = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try {
                NotificationManagerCompat.from(context).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
            } catch (_: SecurityException) {
            }
        }
    }
}

class MechanicMessagingService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        val title = message.notification?.title ?: message.data["title"] ?: return
        val body = message.notification?.body ?: message.data["body"].orEmpty()
        MechanicPush.show(applicationContext, title, body)
    }

    /** The app registers its token on every launch, so a rotated token is picked up then. */
    override fun onNewToken(token: String) = Unit
}
