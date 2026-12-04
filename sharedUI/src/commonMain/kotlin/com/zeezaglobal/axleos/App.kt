package com.zeezaglobal.axleos

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zeezaglobal.axleos.customer.CustomerApp
import com.zeezaglobal.axleos.customer.CustomerViewModel
import com.zeezaglobal.axleos.data.CustomerApi
import com.zeezaglobal.axleos.data.GoogleSignIn
import com.zeezaglobal.axleos.data.InMemoryTokenStore
import com.zeezaglobal.axleos.data.NoPushClient
import com.zeezaglobal.axleos.data.PhoneVerifier
import com.zeezaglobal.axleos.data.PushClient
import com.zeezaglobal.axleos.data.TokenStore
import com.zeezaglobal.axleos.ui.AxleTheme

/**
 * The AxleOS customer app, shared by Android and iOS. Workshop staff use the web portal instead.
 *
 * @param serverUrl where the AxleOS Ktor server runs, e.g. "http://localhost:8080".
 * @param tokenStore keeps the customer signed in between launches.
 * @param push this phone's push notifications (Firebase Cloud Messaging).
 * @param google Google sign-in on this phone; null hides the Google button.
 * @param phoneVerifier Firebase Phone Auth, where the platform has it; null: the server texts the code.
 */
@Composable
fun App(
    serverUrl: String = "http://localhost:$SERVER_PORT",
    tokenStore: TokenStore = InMemoryTokenStore(),
    push: PushClient = NoPushClient,
    google: GoogleSignIn? = null,
    phoneVerifier: PhoneVerifier? = null,
) {
    val viewModel = viewModel { CustomerViewModel(CustomerApi(serverUrl), tokenStore, serverUrl, push, phoneVerifier) }
    AxleTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            CustomerApp(viewModel, google)
        }
    }
}
