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
import com.zeezaglobal.axleos.customerapp.CustomerAppService
import com.zeezaglobal.axleos.customerapp.CustomerRefreshTokenRepository
import com.zeezaglobal.axleos.customerapp.EmulatorSmsSender
import com.zeezaglobal.axleos.customerapp.LogSmsSender
import com.zeezaglobal.axleos.customerapp.Msg91SmsSender
import com.zeezaglobal.axleos.customerapp.PhoneCodeRepository
import com.zeezaglobal.axleos.customerapp.SmsSender
import com.zeezaglobal.axleos.customerapp.customerAppRoutes
import com.zeezaglobal.axleos.customers.CustomerPhoneFixer
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.customers.CustomerService
import com.zeezaglobal.axleos.customers.customerRoutes
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.jobs.JobRepository
import com.zeezaglobal.axleos.jobs.JobService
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

/**
 * @param sms how codes and links reach customers: MSG91 when MSG91_AUTH_KEY is set; otherwise only
 *   logged (and with SMS_TO_EMULATOR=true also delivered to running Android emulators).
 * @param push how notifications reach the customer app; Firebase when FIREBASE_CREDENTIALS is set, else only logged.
 */
fun Application.module(
    config: AppConfig = AppConfig.fromEnv(),
    sms: SmsSender = config.msg91?.let(::Msg91SmsSender)
        ?: if (config.smsToEmulator) EmulatorSmsSender() else LogSmsSender(),
    push: PushSender = config.firebaseCredentialsPath?.let(::FcmPushSender) ?: LogPushSender(),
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
    val customerService = CustomerService(db, customerRepository, branches, config.defaultCountryCode)
    val notificationService = NotificationService(db, push, customerRepository, branches)
    val vehicleService = VehicleService(db, vehicleRepository, customerService, customerRepository, branches, notificationService)
    val customerAppService = CustomerAppService(
        db, tokens, PhoneCodeRepository(), CustomerRefreshTokenRepository(),
        customerRepository, vehicleRepository, branches, sms, config.defaultCountryCode,
    )

    val jobService = JobService(
        db, JobRepository(), vehicleRepository, customerRepository, users, branches,
        VideoStore(config.mediaDir, config.maxVideoBytes), notificationService, customerAppService, sms, config.publicWebUrl,
    )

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
    }
}
