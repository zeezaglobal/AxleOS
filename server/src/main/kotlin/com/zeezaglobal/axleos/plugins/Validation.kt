package com.zeezaglobal.axleos.plugins

/** Input checks shared by sign-up, user management and branches. */
object Validation {
    private val EMAIL_REGEX = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")

    fun email(email: String) {
        if (email.length > 254 || !EMAIL_REGEX.matches(email)) throw BadRequest("Invalid email address")
    }

    fun personName(name: String) {
        if (name.isBlank() || name.trim().length > 120) throw BadRequest("Name must be 1 to 120 characters")
    }

    fun branch(name: String, address: String) {
        if (name.isBlank() || name.trim().length > 120) throw BadRequest("Branch name must be 1 to 120 characters")
        if (address.length > 500) throw BadRequest("Address must be at most 500 characters")
    }

    /** E.164: a plus, the country code and number, up to 15 digits. */
    private val PHONE_REGEX = Regex("^\\+[1-9][0-9]{7,14}$")
    private val REGISTRATION_REGEX = Regex("^[A-Z0-9]{2,15}$")

    /**
     * Puts a phone number in one standard form, so the number staff type and the number the
     * customer signs in with match: "98470 12345", "098470-12345" and "+91 9847012345" all
     * become "+919847012345" when [countryCode] is "91".
     */
    fun normalizePhone(phone: String, countryCode: String): String {
        val cleaned = phone.filterNot { it in " -.()" }
        return when {
            cleaned.startsWith("+") -> cleaned
            cleaned.startsWith("00") -> "+" + cleaned.drop(2)
            cleaned.length == 11 && cleaned.startsWith("0") -> "+$countryCode" + cleaned.drop(1)
            cleaned.length == 10 -> "+$countryCode$cleaned"
            else -> cleaned
        }
    }

    fun phone(phone: String) {
        if (!PHONE_REGEX.matches(phone)) throw BadRequest("Enter a valid mobile number")
    }

    /** Capitals without spaces or dashes: "kl-07 ab 1234" becomes "KL07AB1234". */
    fun normalizeRegistration(registration: String): String =
        registration.filterNot { it in " -." }.uppercase()

    fun registration(registration: String) {
        if (!REGISTRATION_REGEX.matches(registration)) {
            throw BadRequest("Registration number must be 2 to 15 letters and digits")
        }
    }

    fun shortText(label: String, value: String, max: Int) {
        if (value.isBlank() || value.length > max) throw BadRequest("$label must be 1 to $max characters")
    }
}
