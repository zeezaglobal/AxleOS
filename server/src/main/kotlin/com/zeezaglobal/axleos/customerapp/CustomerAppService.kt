package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.api.CustomerProfile
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.FirebaseSignInRequest
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.auth.CustomerPrincipal
import com.zeezaglobal.axleos.auth.TokenService
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.db.AppDatabase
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
 * Customer app sign-in: the customer proves they own a phone number, either with Firebase Phone
 * Auth (the Android app: Google sends the code) or with a one-time code the server texts. Then sees the vehicles every workshop has recorded under that number. Nothing else.
 */
class CustomerAppService(
    private val db: AppDatabase,
    private val tokens: TokenService,
    private val codes: PhoneCodeRepository,
    private val sessions: CustomerRefreshTokenRepository,
    private val customers: CustomerRepository,
    private val vehicles: VehicleRepository,
    private val branches: BranchRepository,
    private val sms: SmsSender,
    private val countryCode: String,
    private val phoneTokens: PhoneTokenVerifier = PhoneTokenVerifier.NotConfigured,
) {
    private val random = SecureRandom()
    private val log = LoggerFactory.getLogger(CustomerAppService::class.java)

    /** Sends a code whether or not any workshop has this number, so it can't be used to look people up. */
    suspend fun requestCode(request: RequestCodeRequest) = sendCode(phone(request.phone))

    /** Texts a sign-in code to [phone] (already normalized). Also used by the job link page. */
    suspend fun sendCode(phone: String) {
        val code = (0 until CODE_LENGTH).joinToString("") { random.nextInt(10).toString() }
        val now = System.currentTimeMillis()
        val sent = db.query {
            val last = codes.find(phone)
            if (last != null && now - last.sentAt < RESEND_AFTER_MS) {
                false
            } else {
                codes.replace(phone, hashCode(phone, code), expiresAt = now + CODE_TTL_MS, sentAt = now)
                true
            }
        }
        if (!sent) throw TooManyRequests("Wait ${RESEND_AFTER_MS / 1000} seconds before asking for another code")
        try {
            sms.send(phone, SmsMessage.LoginCode(code, minutes = (CODE_TTL_MS / 60_000).toInt()))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.error("Couldn't send the sign-in code", e)
            // The code never arrived, so don't make the customer wait out the resend limit.
            db.query { codes.delete(phone) }
            throw ServiceUnavailable("We couldn't send the code. Please try again in a minute.")
        }
    }

    /** The app signed in with Firebase Phone Auth; its ID token carries the verified number. */
    suspend fun signInWithFirebase(request: FirebaseSignInRequest): CustomerTokenResponse {
        if (request.idToken.isBlank()) throw Unauthorized("Sign in with your mobile number")
        val phone = phone(phoneTokens.verifiedPhone(request.idToken))
        return db.query { issueTokens(phone) }
    }

    suspend fun verify(request: VerifyCodeRequest): CustomerTokenResponse {
        val phone = phone(request.phone)
        if (!useCode(phone, request.code)) throw Unauthorized("That code is wrong or has expired")
        return db.query { issueTokens(phone) }
    }

    /**
     * Checks a code sent to [phone] and uses it up if right. Wrong guesses count towards
     * [MAX_ATTEMPTS]; each check runs in its own transaction so a failed attempt is always saved.
     */
    suspend fun useCode(phone: String, code: String): Boolean {
        val now = System.currentTimeMillis()
        return db.query {
            val record = codes.find(phone) ?: return@query false
            if (record.expiresAt < now || record.attempts >= MAX_ATTEMPTS) {
                codes.delete(phone)
                return@query false
            }
            val matches = MessageDigest.isEqual(record.codeHash.toByteArray(), hashCode(phone, code.trim()).toByteArray())
            if (!matches) {
                // After too many wrong guesses the code stops working and a new one is needed.
                if (record.attempts + 1 >= MAX_ATTEMPTS) codes.delete(phone) else codes.recordFailedAttempt(phone, record.attempts + 1)
                return@query false
            }
            codes.delete(phone)
            true
        }
    }

    /** Swaps a refresh token for a new pair. Reusing an old one ends all of that phone's sessions. */
    suspend fun refresh(refreshToken: String): CustomerTokenResponse = db.query {
        val record = sessions.findByHash(tokens.hashRefreshToken(refreshToken)) ?: return@query null
        if (record.revoked) {
            sessions.revokeAllForPhone(record.phone)
            return@query null
        }
        if (record.expiresAt < System.currentTimeMillis()) return@query null
        sessions.revoke(record.id)
        issueTokens(record.phone)
    } ?: throw Unauthorized("Invalid or expired refresh token")

    suspend fun logout(refreshToken: String) = db.query {
        sessions.findByHash(tokens.hashRefreshToken(refreshToken))?.let { sessions.revoke(it.id) }
    }

    suspend fun profile(customer: CustomerPrincipal): CustomerProfile = db.query { profileFor(customer.phone) }

    suspend fun vehicles(customer: CustomerPrincipal): List<MyVehicleDto> = db.query {
        val records = customers.listByPhone(customer.phone)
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

    private fun profileFor(phone: String): CustomerProfile {
        val records = customers.listByPhone(phone) // newest first
        val workshops = branches.listByIds(records.map { it.branchId }.toSet()).map { it.name }
        return CustomerProfile(phone = phone, name = records.firstOrNull()?.name ?: "", workshops = workshops)
    }

    /** Call inside a transaction. */
    private fun issueTokens(phone: String): CustomerTokenResponse {
        val refreshToken = tokens.newRefreshToken()
        sessions.create(phone, tokens.hashRefreshToken(refreshToken), System.currentTimeMillis() + tokens.refreshTokenTtlMillis)
        return CustomerTokenResponse(
            accessToken = tokens.createCustomerAccessToken(phone),
            refreshToken = refreshToken,
            expiresIn = tokens.accessTokenTtlSeconds,
            profile = profileFor(phone),
        )
    }

    private fun phone(raw: String): String = Validation.normalizePhone(raw, countryCode).also(Validation::phone)

    private fun hashCode(phone: String, code: String) = tokens.hmac("sms-code:$phone:$code")

    companion object {
        const val CODE_LENGTH = 6
        const val CODE_TTL_MS = 5 * 60_000L
        const val RESEND_AFTER_MS = 30_000L
        const val MAX_ATTEMPTS = 5
    }
}
