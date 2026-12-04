package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.api.CustomerLoginRequest
import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.CustomerSignUpRequest
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.ResetCustomerPasswordRequest
import com.zeezaglobal.axleos.auth.CustomerPrincipal
import com.zeezaglobal.axleos.auth.PasswordHasher
import com.zeezaglobal.axleos.auth.TokenService
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.EmailNotVerified
import com.zeezaglobal.axleos.plugins.ServiceUnavailable
import com.zeezaglobal.axleos.plugins.TooManyRequests
import com.zeezaglobal.axleos.plugins.Unauthorized
import com.zeezaglobal.axleos.plugins.Validation
import com.zeezaglobal.axleos.vehicles.VehicleRepository
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Customer app sign-in. A customer proves they own either
 * - a phone number: with Firebase Phone Auth (the Android app; Google sends the code) or a code
 *   the server sends by WhatsApp/SMS; or
 * - an email address: an email+password account confirmed by an emailed code, or Google.
 * Once signed in they see the vehicles every workshop recorded under that phone number or email.
 * Nothing else.
 *
 * Email+password accounts can't be used until the address is confirmed, so nobody can sign up
 * with someone else's email and see their vehicles.
 */
class CustomerAppService(
    private val db: AppDatabase,
    private val tokens: TokenService,
    private val hasher: PasswordHasher,
    private val accounts: CustomerAccountRepository,
    private val codes: EmailCodeRepository,
    private val sessions: CustomerRefreshTokenRepository,
    private val customers: CustomerRepository,
    private val vehicles: VehicleRepository,
    private val branches: BranchRepository,
    private val email: EmailSender,
    private val google: GoogleTokenVerifier,
    private val sms: SmsSender,
    private val countryCode: String,
    private val phoneTokens: PhoneTokenVerifier = PhoneTokenVerifier.NotConfigured,
) {
    private val log = LoggerFactory.getLogger(CustomerAppService::class.java)
    private val random = SecureRandom()

    // ---- Email + password ----

    /** Creates the account (or updates one that was never confirmed) and emails a code to confirm it. */
    suspend fun signUp(request: CustomerSignUpRequest) {
        val name = request.name.trim()
        val address = normalize(request.email)
        Validation.personName(name)
        PasswordHasher.validate(request.password)
        val passwordHash = hasher.hash(request.password)
        db.query {
            val existing = accounts.findByEmail(address)
            when {
                existing == null -> accounts.create(address, name, passwordHash, googleSubject = null, emailVerified = false)
                existing.emailVerified -> throw Conflict("There's already an account with this email. Sign in, or reset your password.")
                else -> accounts.updateUnverified(existing.id, name, passwordHash)
            }
        }
        sendCode(CodePurpose.VERIFY_EMAIL, address, quietIfRecent = true)
    }

    /** Confirms the address with the emailed code and signs in. */
    suspend fun verifyEmail(rawEmail: String, code: String): CustomerTokenResponse {
        val address = normalize(rawEmail)
        if (!useCode(CodePurpose.VERIFY_EMAIL, address, code)) throw Unauthorized("That code is wrong or has expired")
        return db.query {
            val account = accounts.findByEmail(address) ?: throw Unauthorized("That code is wrong or has expired")
            accounts.markVerified(account.id)
            issueTokens(address)
        }
    }

    /** "Send the code again" on the confirm screen. Does nothing for unknown or confirmed addresses. */
    suspend fun resendVerification(rawEmail: String) {
        val address = normalize(rawEmail)
        val pending = db.query { accounts.findByEmail(address)?.let { !it.emailVerified } ?: false }
        if (pending) sendCode(CodePurpose.VERIFY_EMAIL, address, quietIfRecent = false)
    }

    suspend fun login(request: CustomerLoginRequest): CustomerTokenResponse {
        val address = normalize(request.email)
        val account = db.query { accounts.findByEmail(address) }
        val hash = account?.passwordHash
        if (hash == null) {
            // Same time as a real check, so response times don't reveal which emails have accounts.
            hasher.verifyDummy(request.password)
            throw Unauthorized(
                if (account != null) "This account signs in with Google" else "Wrong email or password",
            )
        }
        if (!hasher.verify(request.password, hash)) throw Unauthorized("Wrong email or password")
        if (!account.emailVerified) {
            sendCode(CodePurpose.VERIFY_EMAIL, address, quietIfRecent = true)
            throw EmailNotVerified()
        }
        return db.query { issueTokens(address) }
    }

    /** Emails a code to set a new password. Always succeeds, so it doesn't reveal who has an account. */
    suspend fun forgotPassword(rawEmail: String) {
        val address = normalize(rawEmail)
        if (db.query { accounts.findByEmail(address) } != null) sendCode(CodePurpose.RESET_PASSWORD, address, quietIfRecent = true)
    }

    /** Sets the new password and signs in; every other session of this account ends. */
    suspend fun resetPassword(request: ResetCustomerPasswordRequest): CustomerTokenResponse {
        val address = normalize(request.email)
        PasswordHasher.validate(request.newPassword)
        val passwordHash = hasher.hash(request.newPassword)
        if (!useCode(CodePurpose.RESET_PASSWORD, address, request.code)) throw Unauthorized("That code is wrong or has expired")
        return db.query {
            val account = accounts.findByEmail(address) ?: throw Unauthorized("That code is wrong or has expired")
            accounts.setPasswordHash(account.id, passwordHash)
            // The code came to their inbox, so the address is theirs.
            accounts.markVerified(account.id)
            sessions.revokeAllFor(address)
            issueTokens(address)
        }
    }

    // ---- Google ----

    val googleEnabled: Boolean get() = google !== NoGoogleSignIn

    /** Signs in with a Google ID token, creating the account on first use. */
    suspend fun signInWithGoogle(idToken: String): CustomerTokenResponse {
        if (!googleEnabled) throw BadRequest("Google sign-in isn't set up on this server")
        val identity = google.verify(idToken.trim()) ?: throw Unauthorized("Google sign-in didn't work. Try again.")
        return db.query {
            val bySubject = accounts.findByGoogleSubject(identity.subject)
            if (bySubject == null) {
                val byEmail = accounts.findByEmail(identity.email)
                when {
                    byEmail == null -> accounts.create(identity.email, identity.name.ifBlank { identity.email.substringBefore('@') }, null, identity.subject, true)
                    else -> {
                        // An unconfirmed sign-up may have been made by someone else with this address:
                        // Google proves it's this person's, so drop that password.
                        if (!byEmail.emailVerified && byEmail.passwordHash != null) accounts.setPasswordHash(byEmail.id, null)
                        accounts.linkGoogle(byEmail.id, identity.subject, byEmail.name.ifBlank { identity.name })
                    }
                }
            }
            // Signing in by subject keeps working if they change their Gmail address; the session uses the account's email.
            val account = accounts.findByGoogleSubject(identity.subject)!!
            issueTokens(account.email)
        }
    }

    // ---- Phone ----

    /** Sends a sign-in code whether or not any workshop has this number, so it can't be used to look people up. */
    suspend fun requestPhoneCode(rawPhone: String) = sendCode(CodePurpose.PHONE_SIGN_IN, phone(rawPhone), quietIfRecent = false)

    suspend fun verifyPhone(rawPhone: String, code: String): CustomerTokenResponse {
        val phone = phone(rawPhone)
        if (!useCode(CodePurpose.PHONE_SIGN_IN, phone, code)) throw Unauthorized("That code is wrong or has expired")
        return db.query { issueTokens(phone) }
    }

    /** The app signed in with Firebase Phone Auth; its ID token carries the verified number. */
    suspend fun signInWithFirebase(idToken: String): CustomerTokenResponse {
        if (idToken.isBlank()) throw Unauthorized("Sign in with your mobile number")
        val phone = phone(phoneTokens.verifiedPhone(idToken))
        return db.query { issueTokens(phone) }
    }

    // ---- Codes for the job link page ----

    /** Sends a code to answer a quote from the link page, to an email or (WhatsApp/SMS) a phone number. */
    suspend fun sendQuoteCode(address: String) = sendCode(CodePurpose.ANSWER_QUOTE, normalizeAddress(address), quietIfRecent = false)

    suspend fun useQuoteCode(address: String, code: String): Boolean = useCode(CodePurpose.ANSWER_QUOTE, normalizeAddress(address), code)

    // ---- Sessions ----

    /** Swaps a refresh token for a new pair. Reusing an old one ends all of that customer's sessions. */
    suspend fun refresh(refreshToken: String): CustomerTokenResponse = db.query {
        val record = sessions.findByHash(tokens.hashRefreshToken(refreshToken)) ?: return@query null
        if (record.revoked) {
            sessions.revokeAllFor(record.customerKey)
            return@query null
        }
        if (record.expiresAt < System.currentTimeMillis()) return@query null
        sessions.revoke(record.id)
        issueTokens(record.customerKey)
    } ?: throw Unauthorized("Invalid or expired refresh token")

    suspend fun logout(refreshToken: String) = db.query {
        sessions.findByHash(tokens.hashRefreshToken(refreshToken))?.let { sessions.revoke(it.id) }
    }

    suspend fun profile(customer: CustomerPrincipal): CustomerProfile = db.query { profileFor(customer.key) }

    suspend fun vehicles(customer: CustomerPrincipal): List<MyVehicleDto> = db.query {
        val records = customers.listForCustomerKey(customer.key)
        val workshopNames = branches.listByIds(records.map { it.branchId }.toSet()).associate { it.id to it.name }
        vehicles.listForCustomers(records.map { it.id }).map {
            MyVehicleDto(
                id = it.id,
                registrationNumber = it.registrationNumber,
                make = it.make,
                model = it.model,
                year = it.year,
                color = it.color,
                workshopName = workshopNames[it.branchId] ?: "",
                status = it.status,
                statusNote = it.statusNote,
                statusUpdatedAt = it.statusUpdatedAt,
            )
        }
    }

    // ---- Helpers ----

    private fun normalize(raw: String): String = raw.trim().lowercase().also(Validation::email)

    private fun phone(raw: String): String = Validation.normalizePhone(raw, countryCode).also(Validation::phone)

    private fun normalizeAddress(raw: String): String = if ('@' in raw) normalize(raw) else phone(raw)

    /**
     * Sends a new code for [purpose] to an email, or to a phone number by WhatsApp/SMS. Asking again
     * within [RESEND_AFTER_MS] is refused, or with [quietIfRecent] silently skipped (the earlier code still works).
     */
    private suspend fun sendCode(purpose: CodePurpose, address: String, quietIfRecent: Boolean) {
        val code = (0 until CODE_LENGTH).joinToString("") { random.nextInt(10).toString() }
        val now = System.currentTimeMillis()
        val sent = db.query {
            val last = codes.find(purpose, address)
            if (last != null && now - last.sentAt < RESEND_AFTER_MS) {
                false
            } else {
                codes.replace(purpose, address, hashCode(purpose, address, code), expiresAt = now + CODE_TTL_MS, sentAt = now)
                true
            }
        }
        if (!sent) {
            if (quietIfRecent) return
            throw TooManyRequests("Wait ${RESEND_AFTER_MS / 1000} seconds before asking for another code")
        }
        val minutes = CODE_TTL_MS / 60_000
        if ('@' !in address) {
            try {
                sms.send(address, SmsMessage.LoginCode(code, minutes = minutes.toInt()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.error("Couldn't send the {} code", purpose, e)
                // The code never arrived, so don't make the customer wait out the resend limit.
                db.query { codes.delete(purpose, address) }
                throw ServiceUnavailable("We couldn't send the code. Please try again in a minute.")
            }
            return
        }
        val (subject, intro) = when (purpose) {
            CodePurpose.VERIFY_EMAIL -> "Confirm your email for AxleOS" to "Welcome to AxleOS. Enter this code in the app to confirm your email:"
            CodePurpose.RESET_PASSWORD -> "Reset your AxleOS password" to "Enter this code in the app to set a new password:"
            CodePurpose.ANSWER_QUOTE -> "Your AxleOS code" to "Enter this code to answer your mechanic's quote:"
            CodePurpose.PHONE_SIGN_IN -> "Your AxleOS code" to "Enter this code in the app to sign in:"
        }
        try {
            email.send(address, subject, "$intro\n\n$code\n\nIt expires in $minutes minutes. If you didn't ask for it, ignore this email.")
        } catch (e: Exception) {
            log.error("Couldn't send the {} email to {}", purpose, address, e)
            db.query { codes.delete(purpose, address) }
            throw BadRequest("Couldn't send the email. Check the address and try again.")
        }
    }

    /**
     * Checks a code and uses it up if right. Wrong guesses count towards [MAX_ATTEMPTS]; each check
     * runs in its own transaction so a failed attempt is always saved.
     */
    private suspend fun useCode(purpose: CodePurpose, address: String, code: String): Boolean {
        val now = System.currentTimeMillis()
        return db.query {
            val record = codes.find(purpose, address) ?: return@query false
            if (record.expiresAt < now || record.attempts >= MAX_ATTEMPTS) {
                codes.delete(purpose, address)
                return@query false
            }
            val matches = MessageDigest.isEqual(record.codeHash.toByteArray(), hashCode(purpose, address, code.trim()).toByteArray())
            if (!matches) {
                // After too many wrong guesses the code stops working and a new one is needed.
                if (record.attempts + 1 >= MAX_ATTEMPTS) codes.delete(purpose, address)
                else codes.recordFailedAttempt(purpose, address, record.attempts + 1)
                return@query false
            }
            codes.delete(purpose, address)
            true
        }
    }

    /** [key]: the phone number or email they signed in with. */
    private fun profileFor(key: String): CustomerProfile {
        val records = customers.listForCustomerKey(key) // newest first
        val workshops = branches.listByIds(records.map { it.branchId }.toSet()).map { it.name }
        val isEmail = '@' in key
        val accountName = if (isEmail) accounts.findByEmail(key)?.name?.takeIf { it.isNotBlank() } else null
        return CustomerProfile(
            phone = if (isEmail) "" else key,
            email = if (isEmail) key else "",
            name = accountName ?: records.firstOrNull()?.name ?: "",
            workshops = workshops,
        )
    }

    /** Call inside a transaction. */
    private fun issueTokens(address: String): CustomerTokenResponse {
        val refreshToken = tokens.newRefreshToken()
        sessions.create(address, tokens.hashRefreshToken(refreshToken), System.currentTimeMillis() + tokens.refreshTokenTtlMillis)
        return CustomerTokenResponse(
            accessToken = tokens.createCustomerAccessToken(address),
            refreshToken = refreshToken,
            expiresIn = tokens.accessTokenTtlSeconds,
            profile = profileFor(address),
        )
    }

    private fun hashCode(purpose: CodePurpose, address: String, code: String) = tokens.hmac("email-code:${purpose.name}:$address:$code")

    companion object {
        const val CODE_LENGTH = 6
        const val CODE_TTL_MS = 15 * 60_000L
        const val RESEND_AFTER_MS = 60_000L
        const val MAX_ATTEMPTS = 5
    }
}
