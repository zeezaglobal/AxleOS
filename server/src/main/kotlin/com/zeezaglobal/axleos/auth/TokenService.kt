package com.zeezaglobal.axleos.auth

import com.auth0.jwt.JWT
import com.auth0.jwt.JWTVerifier
import com.auth0.jwt.algorithms.Algorithm
import com.zeezaglobal.axleos.config.JwtConfig
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Date
import java.util.UUID
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Access tokens are short-lived signed JWTs (subject = user id).
 * Refresh tokens are long random strings; only their SHA-256 hash is stored.
 */
class TokenService(private val config: JwtConfig) {
    private val algorithm = Algorithm.HMAC256(config.secret)
    private val random = SecureRandom()

    val realm: String get() = config.realm
    val accessTokenTtlSeconds: Long get() = config.accessTokenTtl.inWholeSeconds
    val refreshTokenTtlMillis: Long get() = config.refreshTokenTtl.inWholeMilliseconds

    val verifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.issuer)
        .withAudience(config.audience)
        .withClaim(TYPE_CLAIM, ACCESS_TYPE)
        .build()

    /** Accepts only customer-app tokens; [verifier] accepts only staff tokens. */
    val customerVerifier: JWTVerifier = JWT.require(algorithm)
        .withIssuer(config.issuer)
        .withAudience(config.audience)
        .withClaim(TYPE_CLAIM, CUSTOMER_TYPE)
        .build()

    /** Customer-app access token; the subject is the customer's verified email address. */
    /** [customerKey]: the verified phone number or email (see CustomerPrincipal). */
    fun createCustomerAccessToken(customerKey: String): String {
        val now = System.currentTimeMillis()
        return JWT.create()
            .withIssuer(config.issuer)
            .withAudience(config.audience)
            .withSubject(customerKey)
            .withJWTId(UUID.randomUUID().toString())
            .withClaim(TYPE_CLAIM, CUSTOMER_TYPE)
            .withIssuedAt(Date(now))
            .withExpiresAt(Date(now + config.accessTokenTtl.inWholeMilliseconds))
            .sign(algorithm)
    }

    /** Keyed hash for short secrets like SMS codes, so a database leak can't be brute-forced offline. */
    fun hmac(value: String): String {
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(config.secret.toByteArray(), "HmacSHA256")) }
        return mac.doFinal(value.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    fun createAccessToken(userId: String, role: Role): String {
        val now = System.currentTimeMillis()
        return JWT.create()
            .withIssuer(config.issuer)
            .withAudience(config.audience)
            .withSubject(userId)
            .withJWTId(UUID.randomUUID().toString())
            // Informational for clients. The server always re-reads the role from the database.
            .withClaim(ROLE_CLAIM, role.name)
            .withClaim(TYPE_CLAIM, ACCESS_TYPE)
            .withIssuedAt(Date(now))
            .withExpiresAt(Date(now + config.accessTokenTtl.inWholeMilliseconds))
            .sign(algorithm)
    }

    fun newRefreshToken(): String {
        val bytes = ByteArray(32).also(random::nextBytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun hashRefreshToken(token: String): String =
        MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

    companion object {
        const val ROLE_CLAIM = "role"
        const val TYPE_CLAIM = "typ"
        const val ACCESS_TYPE = "access"
        const val CUSTOMER_TYPE = "customer"
    }
}
