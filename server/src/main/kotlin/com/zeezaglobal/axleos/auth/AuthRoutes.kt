package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.api.ChangePasswordRequest
import com.zeezaglobal.axleos.api.LoginRequest
import com.zeezaglobal.axleos.api.LogoutRequest
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RegisterRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.plugins.ratelimit.rateLimit
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * POST /auth/register         sign up a new workshop: Branch Owner + first branch -> tokens
 * POST /auth/login            email + password -> tokens
 * POST /auth/refresh          refresh token -> new tokens (old one stops working)
 * POST /auth/logout           ends the session for that refresh token
 * GET  /auth/me               the logged-in user, with role and permissions
 * POST /auth/change-password  ends other sessions, returns new tokens
 */
fun Route.authRoutes(auth: AuthService) {
    route("/auth") {
        rateLimit(AUTH_RATE_LIMIT) {
            post("/register") {
                call.respond(HttpStatusCode.Created, auth.register(call.receive<RegisterRequest>()))
            }
            post("/login") {
                call.respond(auth.login(call.receive<LoginRequest>()))
            }
            post("/refresh") {
                call.respond(auth.refresh(call.receive<RefreshRequest>().refreshToken))
            }
        }
        post("/logout") {
            auth.logout(call.receive<LogoutRequest>().refreshToken)
            call.respond(HttpStatusCode.NoContent)
        }
        authenticate(JWT_AUTH) {
            get("/me") {
                call.respond(auth.me(call.currentUser()))
            }
            post("/change-password") {
                call.respond(auth.changePassword(call.currentUser(), call.receive<ChangePasswordRequest>()))
            }
        }
    }
}
