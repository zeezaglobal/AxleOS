package com.zeezaglobal.axleos

import com.zeezaglobal.axleos.auth.AuthService
import com.zeezaglobal.axleos.auth.PasswordHasher
import com.zeezaglobal.axleos.auth.RefreshTokenRepository
import com.zeezaglobal.axleos.auth.TokenService
import com.zeezaglobal.axleos.auth.authRoutes
import com.zeezaglobal.axleos.auth.configureSecurity
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.branches.BranchService
import com.zeezaglobal.axleos.branches.branchRoutes
import com.zeezaglobal.axleos.config.AppConfig
import com.zeezaglobal.axleos.config.firebaseApp
import com.zeezaglobal.axleos.appointments.AppointmentRepository
import com.zeezaglobal.axleos.appointments.AppointmentService
import com.zeezaglobal.axleos.appointments.appointmentRoutes
import com.zeezaglobal.axleos.customerapp.CustomerAppService
import com.zeezaglobal.axleos.customerapp.CustomerRefreshTokenRepository
import com.zeezaglobal.axleos.customerapp.CustomerAccountRepository
import com.zeezaglobal.axleos.customerapp.EmailCodeRepository
import com.zeezaglobal.axleos.customerapp.EmailSender
import com.zeezaglobal.axleos.customerapp.EmulatorSmsSender
import com.zeezaglobal.axleos.customerapp.FirebasePhoneTokenVerifier
import com.zeezaglobal.axleos.customerapp.GoogleIdTokenChecker
import com.zeezaglobal.axleos.customerapp.GoogleTokenVerifier
import com.zeezaglobal.axleos.customerapp.LogEmailSender
import com.zeezaglobal.axleos.customerapp.LogSmsSender
import com.zeezaglobal.axleos.customerapp.Msg91SmsSender
import com.zeezaglobal.axleos.customerapp.NoGoogleSignIn
import com.zeezaglobal.axleos.customerapp.PhoneTokenVerifier
import com.zeezaglobal.axleos.customerapp.SmsSender
import com.zeezaglobal.axleos.customerapp.SmtpEmailSender
import com.zeezaglobal.axleos.customerapp.WhatsAppFirstSender
import com.zeezaglobal.axleos.customerapp.WhatsAppSender
import com.zeezaglobal.axleos.customerapp.customerAppRoutes
import com.zeezaglobal.axleos.customers.CustomerPhoneFixer
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.customers.CustomerService
import com.zeezaglobal.axleos.customers.customerRoutes
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.jobs.JobRepository
import com.zeezaglobal.axleos.jobs.JobService
import com.zeezaglobal.axleos.jobs.VideoCleanup
import com.zeezaglobal.axleos.jobs.VideoStore
import com.zeezaglobal.axleos.jobs.jobRoutes
import com.zeezaglobal.axleos.notifications.FcmPushSender
import com.zeezaglobal.axleos.notifications.LogPushSender
import com.zeezaglobal.axleos.notifications.NotificationService
import com.zeezaglobal.axleos.notifications.PushSender
import com.zeezaglobal.axleos.notifications.notificationRoutes
import com.zeezaglobal.axleos.plugins.configureErrorHandling
import com.zeezaglobal.axleos.users.SuperAdminSeeder
import com.zeezaglobal.axleos.users.UserRepository
import com.zeezaglobal.axleos.users.UserService
import com.zeezaglobal.axleos.users.userRoutes
import com.zeezaglobal.axleos.vehicles.VehicleRepository
import com.zeezaglobal.axleos.vehicles.VehicleService
import com.zeezaglobal.axleos.vehicles.vehicleRoutes
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.partialcontent.PartialContent
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

fun main() {
    embeddedServer(Netty, port = SERVER_PORT, host = "0.0.0.0", module = { module() })
        .start(wait = true)
}

val AppJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

/** WhatsApp (Meta Cloud API) for the messages it has templates for; SMS or the development stand-ins otherwise. */
fun customerMessages(config: AppConfig): SmsSender {
    val msg91 = config.msg91?.let(::Msg91SmsSender)
    val sms = msg91 ?: if (config.smsToEmulator) EmulatorSmsSender() else LogSmsSender()
    val whatsApp = config.whatsApp?.let(::WhatsAppSender) ?: return sms
    return WhatsAppFirstSender(whatsApp, sms, smsDelivers = msg91 != null)
}

/**
 * @param email how codes and links reach customers with an email; SMTP when SMTP_HOST is set, else only logged.
 * @param sms how codes and job updates reach customers by phone: on WhatsApp (Meta Cloud API) when
 *   WHATSAPP_* is set up; texts through MSG91 SMS when its templates are set; otherwise only logged
 *   (and with SMS_TO_EMULATOR=true also delivered to running Android emulators).
 * @param google checks Google sign-in tokens; off unless GOOGLE_CLIENT_IDS is set.
 * @param push how notifications reach the customer app; Firebase when FIREBASE_CREDENTIALS is set, else only logged.
 * @param phoneTokens checks the customer app's Firebase Phone Auth sign-ins; needs FIREBASE_CREDENTIALS too.
 */
fun Application.module(
    config: AppConfig = AppConfig.fromEnv(),
    email: EmailSender = config.smtp?.let(::SmtpEmailSender) ?: LogEmailSender(),
    sms: SmsSender = customerMessages(config),
    google: GoogleTokenVerifier = config.googleClientIds.takeIf { it.isNotEmpty() }?.let(::GoogleIdTokenChecker) ?: NoGoogleSignIn,
    push: PushSender = config.firebaseCredentialsPath?.let(::FcmPushSender) ?: LogPushSender(),
    phoneTokens: PhoneTokenVerifier = config.firebaseCredentialsPath?.let { FirebasePhoneTokenVerifier(firebaseApp(it)) }
        ?: PhoneTokenVerifier.NotConfigured,
) {
    val db = AppDatabase(config.database)
    val users = UserRepository()
    val branches = BranchRepository()
    val refreshTokens = RefreshTokenRepository()
    val hasher = PasswordHasher(config.bcryptCost)
    val tokens = TokenService(config.jwt)

    SuperAdminSeeder(db, users, hasher).seedIfEmpty(config.bootstrapAdmin)
    CustomerPhoneFixer(db, config.defaultCountryCode).run()

    install(ContentNegotiation) { json(AppJson) }
    // Video players fetch videos in ranges (iPhones won't play them otherwise).
    install(PartialContent)
    configureErrorHandling()
    configureSecurity(tokens, db, users, config.loginAttemptsPerMinute)

    val authService = AuthService(db, users, branches, refreshTokens, hasher, tokens)
    val userService = UserService(db, users, branches, refreshTokens, hasher)
    val branchService = BranchService(db, branches)
    val customerRepository = CustomerRepository()
    val vehicleRepository = VehicleRepository()
    val customerAccounts = CustomerAccountRepository()
    val customerSessions = CustomerRefreshTokenRepository()
    val customerService = CustomerService(
        db, customerRepository, branches, config.defaultCountryCode, hasher, customerAccounts, customerSessions,
    )
    val notificationService = NotificationService(db, push, customerRepository, branches)
    val vehicleService = VehicleService(db, vehicleRepository, customerService, customerRepository, branches, notificationService)
    val customerAppService = CustomerAppService(
        db, tokens, hasher, customerAccounts, EmailCodeRepository(), customerSessions,
        customerRepository, vehicleRepository, branches, email, google, sms, config.defaultCountryCode, phoneTokens,
    )

    val jobRepository = JobRepository()
    val videoStore = VideoStore(config.mediaDir, config.maxVideoBytes)
    val jobService = JobService(
        db, jobRepository, vehicleRepository, customerRepository, users, branches,
        videoStore, notificationService, customerAppService, email, sms, config.publicWebUrl,
    )

    val appointmentService = AppointmentService(
        db, AppointmentRepository(), vehicleRepository, customerRepository, branches, notificationService,
    )

    // Videos vanish a week after upload; the first pass runs at startup so a restart catches up.
    launch { VideoCleanup(db, jobRepository, videoStore).runLoop() }

    routing {
        get("/") {
            call.respondText("Ktor: ${Greeting().greet()}")
        }
        authRoutes(authService)
        userRoutes(userService)
        branchRoutes(branchService)
        customerRoutes(customerService)
        vehicleRoutes(vehicleService)
        customerAppRoutes(customerAppService)
        notificationRoutes(notificationService)
        jobRoutes(jobService)
        appointmentRoutes(appointmentService)
    }
}
