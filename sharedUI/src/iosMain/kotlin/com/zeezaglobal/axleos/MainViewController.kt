package com.zeezaglobal.axleos

import androidx.compose.ui.window.ComposeUIViewController
import com.zeezaglobal.axleos.data.IosPushClient
import com.zeezaglobal.axleos.data.UserDefaultsTokenStore
import platform.UIKit.UIViewController

/**
 * The iOS entry point, shown by ContentView.swift.
 *
 * The Simulator reaches the server on the Mac at "localhost". On a real iPhone, change this to
 * the Mac's address on your Wi-Fi, e.g. "http://192.168.1.20:8080".
 */
private const val SERVER_URL = "http://localhost:$SERVER_PORT"

private val push = IosPushClient()

fun MainViewController(): UIViewController = ComposeUIViewController {
    App(serverUrl = SERVER_URL, tokenStore = UserDefaultsTokenStore(), push = push)
}
