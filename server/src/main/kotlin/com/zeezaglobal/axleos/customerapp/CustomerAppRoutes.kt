package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.api.CustomerAuthOptions
import com.zeezaglobal.axleos.api.CustomerLoginRequest
import com.zeezaglobal.axleos.api.CustomerSignUpRequest
import com.zeezaglobal.axleos.api.EmailRequest
import com.zeezaglobal.axleos.api.FirebaseSignInRequest
import com.zeezaglobal.axleos.api.GoogleSignInRequest
import com.zeezaglobal.axleos.api.LogoutRequest
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.ResetCustomerPasswordRequest
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.api.VerifyEmailRequest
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
 * POST /customer-auth/request-code     {phone}                  sends a 6-digit code by WhatsApp/SMS (204)
 * POST /customer-auth/verify           {phone, code}            signs in
 * POST /customer-auth/firebase         {idToken}                signs in with a Firebase Phone Auth ID token
 * POST /customer-auth/signup           {name, email, password}  emails a code to confirm the address (204)
 * POST /customer-auth/verify-email     {email, code}            confirms and signs in
 * POST /customer-auth/resend-code      {email}                  another confirm code (204)
 * POST /customer-auth/login            {email, password}        403 email_not_verified until confirmed
 * POST /customer-auth/google           {idToken}                Google sign-in (creates the account)
 * POST /customer-auth/forgot-password  {email}                  emails a reset code (204)
 * POST /customer-auth/reset-password   {email, code, newPassword}  sets it and signs in
 * POST /customer-auth/refresh          {refreshToken}
 * POST /customer-auth/logout           {refreshToken} (204)
 * GET  /customer-auth/options          which sign-in methods this server offers
 * GET  /customer/me                    name, phone or email, and workshops
 * GET  /customer/vehicles              the customer's own vehicles
 */
fun Route.customerAppRoutes(service: CustomerAppService) {
    route("/customer-auth") {
        get("/options") { call.respond(CustomerAuthOptions(google = service.googleEnabled)) }
        rateLimit(AUTH_RATE_LIMIT) {
            post("/request-code") {
                service.requestPhoneCode(call.receive<RequestCodeRequest>().phone)
                call.respond(HttpStatusCode.NoContent)
            }
            post("/verify") {
                val request = call.receive<VerifyCodeRequest>()
                call.respond(service.verifyPhone(request.phone, request.code))
            }
            post("/firebase") { call.respond(service.signInWithFirebase(call.receive<FirebaseSignInRequest>().idToken)) }
            post("/signup") {
                service.signUp(call.receive<CustomerSignUpRequest>())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/verify-email") {
                val request = call.receive<VerifyEmailRequest>()
                call.respond(service.verifyEmail(request.email, request.code))
            }
            post("/resend-code") {
                service.resendVerification(call.receive<EmailRequest>().email)
                call.respond(HttpStatusCode.NoContent)
            }
            post("/login") { call.respond(service.login(call.receive<CustomerLoginRequest>())) }
            post("/google") { call.respond(service.signInWithGoogle(call.receive<GoogleSignInRequest>().idToken)) }
            post("/forgot-password") {
                service.forgotPassword(call.receive<EmailRequest>().email)
                call.respond(HttpStatusCode.NoContent)
            }
            post("/reset-password") { call.respond(service.resetPassword(call.receive<ResetCustomerPasswordRequest>())) }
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
