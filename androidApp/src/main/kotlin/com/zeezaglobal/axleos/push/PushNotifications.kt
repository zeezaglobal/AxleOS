package com.zeezaglobal.axleos.push

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zeezaglobal.axleos.MainActivity
import com.zeezaglobal.axleos.R
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/**
 * Notification channels and display. The ids match what the server sends
 * (PushChannels on the server), so people can mute announcements but keep vehicle updates.
 */
object PushNotifications {
    const val VEHICLE_STATUS = "vehicle_status"
    const val ANNOUNCEMENTS = "announcements"

    private val _received = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    /** Pushes that arrived while the app was open. */
    val received: SharedFlow<Unit> = _received.asSharedFlow()

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(VEHICLE_STATUS, "Vehicle updates", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "When your workshop moves your vehicle along, e.g. ready for pickup"
                },
                NotificationChannel(ANNOUNCEMENTS, "Workshop announcements", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Offers and news from your workshop"
                },
            ),
        )
    }

    fun canNotify(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** FCM shows pushes itself when the app is in the background; in the foreground the app has to. */
    fun show(context: Context, title: String, body: String, channel: String) {
        _received.tryEmit(Unit)
        if (!canNotify(context)) return
        createChannels(context)
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel.ifEmpty { ANNOUNCEMENTS })
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(if (channel == VEHICLE_STATUS) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(context).notify((System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        } catch (_: SecurityException) {
            // Permission withdrawn between the check and now.
        }
    }
}
