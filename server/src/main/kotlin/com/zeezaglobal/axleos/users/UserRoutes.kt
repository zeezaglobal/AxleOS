package com.zeezaglobal.axleos.users

import com.zeezaglobal.axleos.api.CreateUserRequest
import com.zeezaglobal.axleos.api.ResetPasswordRequest
import com.zeezaglobal.axleos.api.UpdateUserRequest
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
 * GET   /users?branchId=...          users the caller can see
 * POST  /users                       create a user (role below the caller, in the caller's branches)
 * GET   /users/{id}
 * PATCH /users/{id}                  name, role, branches, active
 * POST  /users/{id}/reset-password
 */
fun Route.userRoutes(service: UserService) {
    authenticate(JWT_AUTH) {
        route("/users") {
            get {
                call.respond(service.list(call.currentUser(), call.request.queryParameters["branchId"]))
            }
            post {
                val user = service.create(call.currentUser(), call.receive<CreateUserRequest>())
                call.respond(HttpStatusCode.Created, user)
            }
            get("/{id}") {
                call.respond(service.get(call.currentUser(), call.parameters["id"]!!))
            }
            patch("/{id}") {
                call.respond(service.update(call.currentUser(), call.parameters["id"]!!, call.receive<UpdateUserRequest>()))
            }
            post("/{id}/reset-password") {
                service.resetPassword(call.currentUser(), call.parameters["id"]!!, call.receive<ResetPasswordRequest>())
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
}
