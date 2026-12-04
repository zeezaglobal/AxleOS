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
    /** Development: also deliver every SMS to running Android emulators. */
    val smsToEmulator: Boolean = false,
    /** MSG91 SMS settings. Null: texts are only logged (or sent to emulators in development). */
    val msg91: Msg91Config? = null,
    /** Meta WhatsApp Cloud API settings. Set: sign-in codes and/or job updates go on WhatsApp. */
    val whatsApp: WhatsAppConfig? = null,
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
         * - MSG91_AUTH_KEY, MSG91_OTP_TEMPLATE_ID: send texts through MSG91 (both required to turn it on).
         *   MSG91_JOB_TEMPLATE_ID: optional template for job-update texts with the customer's link.
         *   MSG91_SHORT_URL: "false" to send job links as they are (default: MSG91 shortens them).
         * - WHATSAPP_ACCESS_TOKEN, WHATSAPP_PHONE_NUMBER_ID: send on WhatsApp through Meta's Cloud API,
         *   with WHATSAPP_OTP_TEMPLATE (sign-in codes) and/or WHATSAPP_JOB_TEMPLATE (job updates).
         *   WHATSAPP_LANGUAGE: the templates' language code, default "en". WHATSAPP_API_VERSION: Graph API version.
         * - SMTP_HOST, SMTP_PORT (587), SMTP_USER, SMTP_PASSWORD, EMAIL_FROM: the mail server for
         *   customer emails. If SMTP_HOST is unset, emails (and their codes) are only logged.
         * - GOOGLE_CLIENT_IDS: comma-separated OAuth client ids for Google sign-in in the customer app
         *   (on Android, the web client id). Unset: Google sign-in is off.
         * - SMS_TO_EMULATOR: "true" to also deliver every SMS to running Android emulators
         *   (development only; ADB_PATH overrides where adb is).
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
                smsToEmulator = env("SMS_TO_EMULATOR").equals("true", ignoreCase = true),
                msg91 = msg91FromEnv(env),
                whatsApp = whatsAppFromEnv(env),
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

        private fun msg91FromEnv(env: (String) -> String?): Msg91Config? {
            fun value(name: String) = env(name)?.trim()?.takeIf { it.isNotEmpty() }
            val authKey = value("MSG91_AUTH_KEY") ?: return null
            val otpTemplate = requireNotNull(value("MSG91_OTP_TEMPLATE_ID")) {
                "MSG91_AUTH_KEY is set, so MSG91_OTP_TEMPLATE_ID must be set too"
            }
            return Msg91Config(
                authKey = authKey,
                otpTemplateId = otpTemplate,
                jobTemplateId = value("MSG91_JOB_TEMPLATE_ID"),
                shortUrl = !env("MSG91_SHORT_URL").equals("false", ignoreCase = true),
            )
        }

        private fun whatsAppFromEnv(env: (String) -> String?): WhatsAppConfig? {
            fun value(name: String) = env(name)?.trim()?.takeIf { it.isNotEmpty() }
            val token = value("WHATSAPP_ACCESS_TOKEN") ?: return null
            return WhatsAppConfig(
                accessToken = token,
                phoneNumberId = requireNotNull(value("WHATSAPP_PHONE_NUMBER_ID")) {
                    "WHATSAPP_ACCESS_TOKEN is set, so WHATSAPP_PHONE_NUMBER_ID must be set too"
                },
                otpTemplate = value("WHATSAPP_OTP_TEMPLATE"),
                jobTemplate = value("WHATSAPP_JOB_TEMPLATE"),
                language = value("WHATSAPP_LANGUAGE") ?: "en",
                apiVersion = value("WHATSAPP_API_VERSION") ?: WhatsAppConfig.DEFAULT_API_VERSION,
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

/** MSG91 account and DLT-approved template ids; see Msg91SmsSender for the template variables. */
data class Msg91Config(
    val authKey: String,
    val otpTemplateId: String,
    val jobTemplateId: String? = null,
    val shortUrl: Boolean = true,
    val baseUrl: String = "https://control.msg91.com",
) {
    override fun toString() = "Msg91Config(otpTemplateId=$otpTemplateId, jobTemplateId=$jobTemplateId, shortUrl=$shortUrl)"
}

/** Meta WhatsApp Cloud API: the business phone number and the approved templates; see WhatsAppSender. */
data class WhatsAppConfig(
    /** A permanent System User token with whatsapp_business_messaging permission. */
    val accessToken: String,
    /** WhatsApp Manager / App dashboard → WhatsApp → API Setup → Phone number ID (not the number). */
    val phoneNumberId: String,
    /** Authentication template with a "Copy code" button, for sign-in codes. */
    val otpTemplate: String? = null,
    /** Utility template for job updates. */
    val jobTemplate: String? = null,
    val language: String = "en",
    val apiVersion: String = DEFAULT_API_VERSION,
    val baseUrl: String = "https://graph.facebook.com",
) {
    init {
        require(otpTemplate != null || jobTemplate != null) {
            "WhatsApp is set up, so WHATSAPP_OTP_TEMPLATE or WHATSAPP_JOB_TEMPLATE must be set too"
        }
    }

    override fun toString() =
        "WhatsAppConfig(phoneNumberId=$phoneNumberId, otpTemplate=$otpTemplate, jobTemplate=$jobTemplate, language=$language, apiVersion=$apiVersion)"

    companion object {
        const val DEFAULT_API_VERSION = "v23.0"
    }
}

data class BootstrapAdmin(
    val email: String,
    /** Null means generate one and log it. */
    val password: String?,
    val name: String = "Super Admin",
)
