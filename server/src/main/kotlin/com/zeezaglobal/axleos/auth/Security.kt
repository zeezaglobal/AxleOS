package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.api.ErrorResponse
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.users.UserRepository
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.ratelimit.RateLimitName
import io.ktor.server.response.respond
import kotlin.time.Duration.Companion.minutes

/** Name of the JWT provider; wrap routes in `authenticate(JWT_AUTH) { ... }`. */
const val JWT_AUTH = "auth-jwt"

/** JWT provider for the customer app; wrap routes in `authenticate(CUSTOMER_AUTH) { ... }`. */
const val CUSTOMER_AUTH = "auth-customer"

/** Rate limit applied to login and refresh, per client IP. */
val AUTH_RATE_LIMIT = RateLimitName("auth")

fun Application.configureSecurity(
    tokens: TokenService,
    db: AppDatabase,
    users: UserRepository,
    authAttemptsPerMinute: Int,
) {
    install(Authentication) {
        jwt(JWT_AUTH) {
            realm = tokens.realm
            verifier(tokens.verifier)
            validate { credential ->
                val userId = credential.payload.subject ?: return@validate null
                val user = db.query { users.findById(userId) }
                if (user == null || !user.active) null
                else UserPrincipal(id = user.id, email = user.email, role = user.role, branchIds = user.branchIds)
            }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ErrorResponse("unauthorized", "Missing, invalid or expired access token"),
                )
            }
        }
        jwt(CUSTOMER_AUTH) {
            realm = tokens.realm
            verifier(tokens.customerVerifier)
            validate { credential -> credential.payload.subject?.let(::CustomerPrincipal) }
            challenge { _, _ ->
                call.respond(
                    HttpStatusCode.Unauthorized,
                    ErrorResponse("unauthorized", "Missing, invalid or expired access token"),
                )
            }
        }
    }

    install(RateLimit) {
        register(AUTH_RATE_LIMIT) {
            rateLimiter(limit = authAttemptsPerMinute, refillPeriod = 1.minutes)
            requestKey { call -> call.request.origin.remoteHost }
        }
    }
}
