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
import com.zeezaglobal.axleos.customerapp.LogSmsSender
import com.zeezaglobal.axleos.customerapp.PhoneCodeRepository
import com.zeezaglobal.axleos.customerapp.SmsSender
import com.zeezaglobal.axleos.customerapp.customerAppRoutes
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.customers.CustomerService
import com.zeezaglobal.axleos.customers.customerRoutes
import com.zeezaglobal.axleos.db.AppDatabase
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

/** @param sms how sign-in codes reach customers; the default only logs them. */
fun Application.module(config: AppConfig = AppConfig.fromEnv(), sms: SmsSender = LogSmsSender()) {
    val db = AppDatabase(config.database)
    val users = UserRepository()
    val branches = BranchRepository()
    val refreshTokens = RefreshTokenRepository()
    val hasher = PasswordHasher(config.bcryptCost)
    val tokens = TokenService(config.jwt)

    SuperAdminSeeder(db, users, hasher).seedIfEmpty(config.bootstrapAdmin)

    install(ContentNegotiation) { json(AppJson) }
    configureErrorHandling()
    configureSecurity(tokens, db, users, config.loginAttemptsPerMinute)

    val authService = AuthService(db, users, branches, refreshTokens, hasher, tokens)
    val userService = UserService(db, users, branches, refreshTokens, hasher)
    val branchService = BranchService(db, branches)
    val customerRepository = CustomerRepository()
    val vehicleRepository = VehicleRepository()
    val customerService = CustomerService(db, customerRepository, branches, config.defaultCountryCode)
    val vehicleService = VehicleService(db, vehicleRepository, customerService)
    val customerAppService = CustomerAppService(
        db, tokens, PhoneCodeRepository(), CustomerRefreshTokenRepository(),
        customerRepository, vehicleRepository, branches, sms, config.defaultCountryCode,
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
    }
}
