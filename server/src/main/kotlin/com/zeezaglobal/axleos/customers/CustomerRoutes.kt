package com.zeezaglobal.axleos.customers

import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.ResetPasswordRequest
import com.zeezaglobal.axleos.api.UpdateCustomerRequest
import com.zeezaglobal.axleos.auth.JWT_AUTH
import com.zeezaglobal.axleos.auth.currentUser
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.patch
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * GET  /customers?branchId=...   customers the caller can see, newest first
 * POST /customers                add a customer to one of the caller's branches
 * GET  /customers/{id}
 * PATCH /customers/{id}              {name?, phone?, email?}
 * POST /customers/{id}/password     {newPassword}: set their app password (by their email)
 */
fun Route.customerRoutes(service: CustomerService) {
    authenticate(JWT_AUTH) {
        route("/customers") {
            get {
                call.respond(service.list(call.currentUser(), call.request.queryParameters["branchId"]))
            }
            post {
                call.respond(HttpStatusCode.Created, service.create(call.currentUser(), call.receive<CreateCustomerRequest>()))
            }
            get("/{id}") {
                call.respond(service.get(call.currentUser(), call.parameters["id"]!!))
            }
            patch("/{id}") {
                call.respond(service.update(call.currentUser(), call.parameters["id"]!!, call.receive<UpdateCustomerRequest>()))
            }
            post("/{id}/password") {
                service.setPassword(call.currentUser(), call.parameters["id"]!!, call.receive<ResetPasswordRequest>())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
