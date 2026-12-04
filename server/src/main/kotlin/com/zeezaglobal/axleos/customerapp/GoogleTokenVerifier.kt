package com.zeezaglobal.axleos.customerapp

import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/** Who Google says signed in: only returned for a verified email. */
data class GoogleIdentity(val subject: String, val email: String, val name: String)

/** Checks the ID token the app got from Google sign-in. */
fun interface GoogleTokenVerifier {
    /** The identity in [idToken], or null if it isn't a valid token for this app. */
    suspend fun verify(idToken: String): GoogleIdentity?
}

/**
 * Verifies Google ID tokens: Google's signature (keys fetched and cached from Google), expiry,
 * issuer, and that the token was issued for one of our OAuth client ids.
 *
 * @param clientIds the OAuth client ids the app asks Google for tokens with. On Android that's
 *   the *web* client id passed to Credential Manager as the server client id.
 */
class GoogleIdTokenChecker(clientIds: List<String>) : GoogleTokenVerifier {
    private val log = LoggerFactory.getLogger(GoogleIdTokenChecker::class.java)
    private val verifier = GoogleIdTokenVerifier.Builder(NetHttpTransport(), GsonFactory.getDefaultInstance())
        .setAudience(clientIds)
        .build()

    override suspend fun verify(idToken: String): GoogleIdentity? = withContext(Dispatchers.IO) {
        val token = try {
            verifier.verify(idToken)
        } catch (e: Exception) {
            log.warn("Couldn't check a Google ID token: {}", e.message)
            null
        } ?: return@withContext null
        val payload = token.payload
        val email = payload.email?.trim()?.lowercase()
        if (email.isNullOrEmpty() || payload.emailVerified != true) return@withContext null
        GoogleIdentity(subject = payload.subject, email = email, name = (payload["name"] as? String).orEmpty())
    }
}

/** When GOOGLE_CLIENT_IDS isn't set: Google sign-in is turned off. */
object NoGoogleSignIn : GoogleTokenVerifier {
    override suspend fun verify(idToken: String): GoogleIdentity? = null
}
