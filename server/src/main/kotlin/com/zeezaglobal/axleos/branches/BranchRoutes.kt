package com.zeezaglobal.axleos.branches

import com.zeezaglobal.axleos.api.CreateBranchRequest
import com.zeezaglobal.axleos.api.UpdateBranchRequest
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
 * GET   /branches        branches the caller can see
 * POST  /branches        super admin only
 * GET   /branches/{id}
 * PATCH /branches/{id}   super admin, or an owner of that branch
 */
fun Route.branchRoutes(service: BranchService) {
    authenticate(JWT_AUTH) {
        route("/branches") {
            get {
                call.respond(service.list(call.currentUser()))
            }
            post {
                call.respond(HttpStatusCode.Created, service.create(call.currentUser(), call.receive<CreateBranchRequest>()))
            }
            get("/{id}") {
                call.respond(service.get(call.currentUser(), call.parameters["id"]!!))
            }
            patch("/{id}") {
                call.respond(service.update(call.currentUser(), call.parameters["id"]!!, call.receive<UpdateBranchRequest>()))
            }
        }
    }
}
