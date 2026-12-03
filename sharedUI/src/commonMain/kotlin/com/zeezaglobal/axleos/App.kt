package com.zeezaglobal.axleos

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zeezaglobal.axleos.customer.CustomerApp
import com.zeezaglobal.axleos.customer.CustomerViewModel
import com.zeezaglobal.axleos.data.CustomerApi
import com.zeezaglobal.axleos.data.InMemoryTokenStore
import com.zeezaglobal.axleos.data.TokenStore

/**
 * The AxleOS customer app, shared by Android and iOS. Workshop staff use the web portal instead.
 *
 * @param serverUrl where the AxleOS Ktor server runs, e.g. "http://localhost:8080".
 * @param tokenStore keeps the customer signed in between launches.
 */
@Composable
fun App(
    serverUrl: String = "http://localhost:$SERVER_PORT",
    tokenStore: TokenStore = InMemoryTokenStore(),
) {
    val viewModel = viewModel { CustomerViewModel(CustomerApi(serverUrl), tokenStore, serverUrl) }
    MaterialTheme {
        Surface {
            CustomerApp(viewModel)
        }
    }
}
