package com.zeezaglobal.axleos.data

/** Google sign-in on this platform (Android: Credential Manager). */
fun interface GoogleSignIn {
    /**
     * Shows Google's account picker and returns the ID token for the server, or null if the
     * customer closed it. Throws if sign-in failed.
     */
    suspend fun idToken(): String?
}
