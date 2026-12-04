package com.zeezaglobal.axleos.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** What happened after asking for a code. */
sealed interface PhoneCodeResult {
    /** A code is on its way; the customer types it in. */
    data object CodeSent : PhoneCodeResult

    /** The phone was verified without typing a code (Android can read the SMS itself). */
    data class Verified(val idToken: String) : PhoneCodeResult
}

/**
 * Proves the customer owns a phone number through the platform (Firebase Phone Auth on Android),
 * and returns a Firebase ID token the server checks. Without one, the app asks the AxleOS server
 * to text the code instead.
 */
interface PhoneVerifier {
    /** Sends a code to [phone], in international format, e.g. "+919847012345". */
    suspend fun sendCode(phone: String, resend: Boolean = false): PhoneCodeResult

    /** Checks the code the customer typed and returns the ID token. */
    suspend fun verify(code: String): String

    /** ID tokens from codes the phone read itself after the code screen was shown. */
    val autoVerified: Flow<String> get() = emptyFlow()
}

/** A problem the customer can act on, already worded for them. */
class PhoneVerificationException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** "98470 12345" becomes "+919847012345"; numbers with a country code are kept. Same rules as the server. */
fun internationalPhone(phone: String, countryCode: String = "91"): String {
    val cleaned = phone.filterNot { it in " -.()" }
    return when {
        cleaned.startsWith("+") -> cleaned
        cleaned.startsWith("00") -> "+" + cleaned.drop(2)
        cleaned.length == 11 && cleaned.startsWith("0") -> "+$countryCode" + cleaned.drop(1)
        cleaned.length == 10 -> "+$countryCode$cleaned"
        else -> "+$cleaned"
    }
}
