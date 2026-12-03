package com.zeezaglobal.axleos.push

import android.Manifest
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.zeezaglobal.axleos.api.DevicePlatform
import com.zeezaglobal.axleos.data.PushClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Firebase Cloud Messaging for the customer app. It outlives activities (the view model keeps it),
 * so it holds the application context, and asks for permission through whichever activity is showing.
 */
class FcmPushClient(context: Context) : PushClient {
    private val context = context.applicationContext

    override val platform = DevicePlatform.ANDROID

    override val received: Flow<Unit> = PushNotifications.received

    /** Firebase only starts when the build has google-services.json. */
    private val firebaseReady: Boolean
        get() = FirebaseApp.getApps(context).isNotEmpty()

    override suspend fun token(): String? {
        if (!firebaseReady) {
            Log.i(TAG, "Push off: this build has no google-services.json")
            return null
        }
        return suspendCancellableCoroutine { continuation ->
            FirebaseMessaging.getInstance().token.addOnCompleteListener { task ->
                if (!task.isSuccessful) Log.w(TAG, "Couldn't get the FCM token", task.exception)
                continuation.resume(if (task.isSuccessful) task.result else null)
            }
        }
    }

    override fun requestPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && firebaseReady && !PushNotifications.canNotify(context)) {
            permissionLauncher?.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        private const val TAG = "AxlePush"
        private var permissionLauncher: ActivityResultLauncher<String>? = null

        /** Call in the activity's onCreate: it can then ask for the notification permission while it's showing. */
        fun attach(activity: ComponentActivity) {
            val launcher = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
            permissionLauncher = launcher
            activity.lifecycle.addObserver(object : DefaultLifecycleObserver {
                override fun onDestroy(owner: LifecycleOwner) {
                    if (permissionLauncher === launcher) permissionLauncher = null
                }
            })
        }
    }
}
