package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.api.FirebaseSignInRequest
import com.zeezaglobal.axleos.api.LogoutRequest
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.auth.AUTH_RATE_LIMIT
import com.zeezaglobal.axleos.auth.CUSTOMER_AUTH
import com.zeezaglobal.axleos.auth.currentCustomer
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
 * Customer app. Staff tokens don't work here, and customer tokens don't work on staff endpoints.
 *
 * POST /customer-auth/request-code   {phone}        texts a 6-digit code (204)
 * POST /customer-auth/verify         {phone, code}  signs in
 * POST /customer-auth/firebase       {idToken}      signs in with a Firebase Phone Auth ID token
 * POST /customer-auth/refresh        {refreshToken}
 * POST /customer-auth/logout         {refreshToken} (204)
 * GET  /customer/me                  name, phone and workshops
 * GET  /customer/vehicles            the customer's own vehicles
 */
fun Route.customerAppRoutes(service: CustomerAppService) {
    route("/customer-auth") {
        rateLimit(AUTH_RATE_LIMIT) {
            post("/request-code") {
                service.requestCode(call.receive<RequestCodeRequest>())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/verify") {
                call.respond(service.verify(call.receive<VerifyCodeRequest>()))
            }
            post("/firebase") {
                call.respond(service.signInWithFirebase(call.receive<FirebaseSignInRequest>()))
            }
            post("/refresh") {
                call.respond(service.refresh(call.receive<RefreshRequest>().refreshToken))
            }
        }
        post("/logout") {
            service.logout(call.receive<LogoutRequest>().refreshToken)
            call.respond(HttpStatusCode.NoContent)
        }
    }
    authenticate(CUSTOMER_AUTH) {
        route("/customer") {
            get("/me") { call.respond(service.profile(call.currentCustomer())) }
            get("/vehicles") { call.respond(service.vehicles(call.currentCustomer())) }
        }
    }
}
