package com.zeezaglobal.axleos.customerapp

import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.zeezaglobal.axleos.plugins.ServiceUnavailable
import com.zeezaglobal.axleos.plugins.Unauthorized
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Checks a Firebase ID token from the customer app and returns the phone number Firebase verified,
 * e.g. "+919847012345". Throws [Unauthorized] for a token that isn't valid or isn't a phone sign-in.
 */
fun interface PhoneTokenVerifier {
    suspend fun verifiedPhone(idToken: String): String

    companion object {
        /** When FIREBASE_CREDENTIALS isn't set: the app's Firebase sign-in can't be checked. */
        val NotConfigured = PhoneTokenVerifier {
            throw ServiceUnavailable("Phone sign-in isn't set up on this server yet")
        }
    }
}

/** Firebase Phone Auth: Google sends and checks the code; the server only checks the resulting ID token. */
class FirebasePhoneTokenVerifier(app: FirebaseApp) : PhoneTokenVerifier {
    private val auth = FirebaseAuth.getInstance(app)
    private val log = LoggerFactory.getLogger(FirebasePhoneTokenVerifier::class.java)

    init {
        log.info("Customer sign-in: Firebase Phone Auth tokens accepted")
    }

    override suspend fun verifiedPhone(idToken: String): String = withContext(Dispatchers.IO) {
        val token = try {
            // Checks the signature, expiry, and that it was issued for this Firebase project.
            auth.verifyIdToken(idToken)
        } catch (e: FirebaseAuthException) {
            log.info("Firebase ID token refused: {}", e.message)
            throw Unauthorized("Your sign-in didn't go through. Ask for a new code.")
        } catch (e: IllegalArgumentException) {
            throw Unauthorized("Your sign-in didn't go through. Ask for a new code.")
        }
        val provider = (token.claims["firebase"] as? Map<*, *>)?.get("sign_in_provider")
        val phone = token.claims["phone_number"] as? String
        if (provider != "phone" || phone.isNullOrBlank()) throw Unauthorized("Sign in with your mobile number")
        phone
    }
}
