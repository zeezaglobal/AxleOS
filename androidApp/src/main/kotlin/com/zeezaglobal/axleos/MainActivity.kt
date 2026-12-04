package com.zeezaglobal.axleos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import com.zeezaglobal.axleos.auth.FirebasePhoneVerifier
import com.zeezaglobal.axleos.push.FcmPushClient
import com.zeezaglobal.axleos.push.PushNotifications
import com.zeezaglobal.axleos.ui.AxleTheme
import com.zeezaglobal.axleos.ui.SplashScreen

/**
 * Set at build time (axleos.serverUrl Gradle property). The default, "http://localhost:8080", reaches
 * the PC's Ktor server after `adb reverse tcp:8080 tcp:8080`.
 */
private val SERVER_URL = BuildConfig.SERVER_URL

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val tokenStore = FileTokenStore(applicationContext)
        FcmPushClient.attach(this)
        val push = FcmPushClient(this)
        FirebasePhoneVerifier.attach(this)
        // Google sends and checks the sign-in code (Firebase Phone Auth).
        val phoneVerifier = FirebasePhoneVerifier.create(applicationContext)
        PushNotifications.createChannels(this)
        val google = BuildConfig.GOOGLE_WEB_CLIENT_ID.takeIf { it.isNotBlank() }?.let { CredentialManagerGoogleSignIn(this, it) }
        setContent {
            var showSplash by remember { mutableStateOf(true) }
            AxleTheme {
                if (showSplash) {
                    SplashScreen(logo = painterResource(R.drawable.axle_logo)) { showSplash = false }
                } else {
                    App(serverUrl = SERVER_URL, tokenStore = tokenStore, push = push, phoneVerifier = phoneVerifier, google = google)
                }
            }
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
