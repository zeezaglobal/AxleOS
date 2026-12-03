package com.zeezaglobal.axleos

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview

/**
 * The phone reaches the server through "localhost" after `adb reverse tcp:8080 tcp:8080`,
 * which forwards the phone's port 8080 to the PC running the Ktor server.
 */
private const val SERVER_URL = "http://localhost:$SERVER_PORT"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val tokenStore = FileTokenStore(applicationContext)
        setContent {
            App(serverUrl = SERVER_URL, tokenStore = tokenStore)
        }
    }
}

@Preview
@Composable
fun AppAndroidPreview() {
    App()
}
