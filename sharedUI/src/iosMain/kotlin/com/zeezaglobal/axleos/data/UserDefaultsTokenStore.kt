package com.zeezaglobal.axleos.data

import platform.Foundation.NSUserDefaults

/**
 * Keeps the refresh token between launches.
 *
 * Development stand-in: UserDefaults is private to the app but isn't encrypted and is included
 * in device backups. Move this to the Keychain before release.
 */
class UserDefaultsTokenStore : TokenStore {
    private val defaults = NSUserDefaults.standardUserDefaults

    override fun loadRefreshToken(): String? = defaults.stringForKey(KEY)?.takeIf { it.isNotBlank() }

    override fun saveRefreshToken(token: String?) {
        if (token == null) defaults.removeObjectForKey(KEY) else defaults.setObject(token, forKey = KEY)
    }

    private companion object {
        const val KEY = "axleos.refreshToken"
    }
}
