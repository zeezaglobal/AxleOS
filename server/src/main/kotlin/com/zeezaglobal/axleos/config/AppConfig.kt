package com.zeezaglobal.axleos.config

import com.zeezaglobal.axleos.customerapp.SmtpConfig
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
    /** Path to a Firebase service-account JSON file. Unset: pushes are only logged. */
    val firebaseCredentialsPath: String? = null,
    /** Where mechanics' videos are stored. */
    val mediaDir: String = "./data/media",
    /** The web portal's address, for the links customers get, e.g. "https://app.axleos.in". */
    val publicWebUrl: String = "http://localhost:5173",
    /** Largest video a mechanic can upload. */
    val maxVideoBytes: Long = 300L * 1024 * 1024,
    /** Mail server for customer emails (sign-up codes, quotes). Unset: emails are only logged. */
    val smtp: SmtpConfig? = null,
    /** OAuth client ids Google ID tokens may be issued for. Empty: Google sign-in is off. */
    val googleClientIds: List<String> = emptyList(),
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
         * - FIREBASE_CREDENTIALS: path to the Firebase service-account JSON, for push notifications.
         * - MEDIA_DIR: where videos are stored, default ./data/media.
         * - PUBLIC_WEB_URL: the web portal's address, used in links sent to customers.
         * - SMTP_HOST, SMTP_PORT (587), SMTP_USER, SMTP_PASSWORD, EMAIL_FROM: the mail server for
         *   customer emails. If SMTP_HOST is unset, emails (and their codes) are only logged.
         * - GOOGLE_CLIENT_IDS: comma-separated OAuth client ids for Google sign-in in the customer app
         *   (on Android, the web client id). Unset: Google sign-in is off.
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
                firebaseCredentialsPath = env("FIREBASE_CREDENTIALS")?.takeIf { it.isNotBlank() },
                mediaDir = env("MEDIA_DIR")?.takeIf { it.isNotBlank() } ?: "./data/media",
                publicWebUrl = env("PUBLIC_WEB_URL")?.takeIf { it.isNotBlank() }?.trimEnd('/') ?: "http://localhost:5173",
                defaultCountryCode = env("DEFAULT_COUNTRY_CODE")?.trim()?.removePrefix("+")?.takeIf { it.isNotEmpty() } ?: "91",
                smtp = env("SMTP_HOST")?.takeIf { it.isNotBlank() }?.let { host ->
                    SmtpConfig(
                        host = host.trim(),
                        port = env("SMTP_PORT")?.trim()?.toIntOrNull() ?: 587,
                        username = env("SMTP_USER")?.takeIf { it.isNotBlank() },
                        password = env("SMTP_PASSWORD")?.takeIf { it.isNotBlank() },
                        from = env("EMAIL_FROM")?.takeIf { it.isNotBlank() } ?: env("SMTP_USER") ?: "no-reply@axleos.local",
                    )
                },
                googleClientIds = env("GOOGLE_CLIENT_IDS").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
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
