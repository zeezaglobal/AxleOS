package com.zeezaglobal.axleos.auth

import at.favre.lib.crypto.bcrypt.BCrypt
import com.zeezaglobal.axleos.plugins.BadRequest

/** BCrypt password hashing. [cost] 12 takes roughly 250 ms per hash, which slows down guessing. */
class PasswordHasher(private val cost: Int = 12) {

    /** Used when the email doesn't exist, so a failed login takes as long either way. */
    private val dummyHash: String by lazy { hash("not-a-real-password") }

    fun hash(password: String): String = BCrypt.withDefaults().hashToString(cost, password.toCharArray())

    fun verify(password: String, hash: String): Boolean {
        if (password.toByteArray().size > MAX_BYTES) return false
        return BCrypt.verifyer().verify(password.toCharArray(), hash).verified
    }

    /** Burns the same time as a real check; call it when the user isn't found. */
    fun verifyDummy(password: String) {
        verify(password.take(MAX_BYTES), dummyHash)
    }

    companion object {
        const val MIN_LENGTH = 8

        /** BCrypt only uses the first 72 bytes, so longer passwords are rejected. */
        const val MAX_BYTES = 72

        fun validate(password: String) {
            if (password.length < MIN_LENGTH) throw BadRequest("Password must be at least $MIN_LENGTH characters")
            if (password.toByteArray().size > MAX_BYTES) throw BadRequest("Password must be at most $MAX_BYTES bytes")
            if (password.isBlank()) throw BadRequest("Password can't be blank")
        }
    }
}
