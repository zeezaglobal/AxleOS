package com.zeezaglobal.axleos.config

import org.slf4j.LoggerFactory
import java.security.SecureRandom
import java.util.Base64
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.minutes

data class AppConfig(
    val jwt: JwtConfig,
    val database: DatabaseConfig,
    /** Super admin created on first start, when there are no users yet. */
    val bootstrapAdmin: BootstrapAdmin,
    /** Login attempts allowed per client IP per minute. */
    val loginAttemptsPerMinute: Int = 10,
    /** BCrypt work factor. Tests lower it to stay fast. */
    val bcryptCost: Int = 12,
    /** Added to 10-digit phone numbers typed without one, e.g. "91" for India. */
    val defaultCountryCode: String = "91",
) {
    companion object {
        private val log = LoggerFactory.getLogger(AppConfig::class.java)

        /**
         * Reads settings from environment variables:
         * - JWT_SECRET: signing key, at least 32 characters. If unset, a random key is generated
         *   on each start, so every token becomes invalid when the server restarts.
         * - JWT_ISSUER, JWT_AUDIENCE: optional, default "axleos".
         * - DB_URL, DB_USER, DB_PASSWORD: default is an H2 file database in ./data.
         *   For PostgreSQL use e.g. DB_URL=jdbc:postgresql://localhost:5432/axleos.
         * - SUPERADMIN_EMAIL, SUPERADMIN_PASSWORD: first super admin. If the password is unset,
         *   a random one is generated and printed in the log once.
         * - DEFAULT_COUNTRY_CODE: for phone numbers typed without one, default "91".
         */
        fun fromEnv(env: (String) -> String? = System::getenv): AppConfig {
            val secret = env("JWT_SECRET")?.takeIf { it.isNotBlank() } ?: run {
                log.warn("JWT_SECRET is not set: using a random key. Tokens will stop working when the server restarts.")
                randomSecret()
            }
            require(secret.length >= 32) { "JWT_SECRET must be at least 32 characters" }

            return AppConfig(
                jwt = JwtConfig(
                    secret = secret,
                    issuer = env("JWT_ISSUER") ?: "axleos",
                    audience = env("JWT_AUDIENCE") ?: "axleos",
                ),
                database = DatabaseConfig(
                    url = env("DB_URL") ?: "jdbc:h2:file:./data/axleos;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE",
                    user = env("DB_USER") ?: "sa",
                    password = env("DB_PASSWORD") ?: "",
                ),
                bootstrapAdmin = BootstrapAdmin(
                    email = env("SUPERADMIN_EMAIL") ?: "admin@axleos.local",
                    password = env("SUPERADMIN_PASSWORD")?.takeIf { it.isNotBlank() },
                ),
                defaultCountryCode = env("DEFAULT_COUNTRY_CODE")?.trim()?.removePrefix("+")?.takeIf { it.isNotEmpty() } ?: "91",
            )
        }

        fun randomSecret(): String {
            val bytes = ByteArray(48).also { SecureRandom().nextBytes(it) }
            return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        }
    }
}

data class JwtConfig(
    val secret: String,
    val issuer: String,
    val audience: String,
    val realm: String = "AxleOS",
    val accessTokenTtl: Duration = 15.minutes,
    val refreshTokenTtl: Duration = 30.days,
)

data class DatabaseConfig(
    val url: String,
    val user: String,
    val password: String,
)

data class BootstrapAdmin(
    val email: String,
    /** Null means generate one and log it. */
    val password: String?,
    val name: String = "Super Admin",
)
