package com.zeezaglobal.axleos.data

/**
 * Keeps the refresh token between app launches so the user stays signed in.
 * The access token is short-lived and only kept in memory.
 */
interface TokenStore {
    fun loadRefreshToken(): String?
    fun saveRefreshToken(token: String?)
}

/** For previews and tests: forgets everything when the app closes. */
class InMemoryTokenStore : TokenStore {
    private var token: String? = null
    override fun loadRefreshToken(): String? = token
    override fun saveRefreshToken(token: String?) {
        this.token = token
    }
}
