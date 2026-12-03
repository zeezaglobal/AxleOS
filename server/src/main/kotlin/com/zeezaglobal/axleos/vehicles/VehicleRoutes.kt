package com.zeezaglobal.axleos.vehicles

import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.UpdateVehicleStatusRequest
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
 * GET  /vehicles?branchId=...&customerId=...   vehicles the caller can see, newest first
 * POST /vehicles                               add a vehicle to a customer
 * GET  /vehicles/{id}
 * PATCH /vehicles/{id}/status                {status, note}  notifies the customer
 */
fun Route.vehicleRoutes(service: VehicleService) {
    authenticate(JWT_AUTH) {
        route("/vehicles") {
            get {
                val params = call.request.queryParameters
                call.respond(service.list(call.currentUser(), params["branchId"], params["customerId"]))
            }
            post {
                call.respond(HttpStatusCode.Created, service.create(call.currentUser(), call.receive<CreateVehicleRequest>()))
            }
            get("/{id}") {
                call.respond(service.get(call.currentUser(), call.parameters["id"]!!))
            }
            patch("/{id}/status") {
                val request = call.receive<UpdateVehicleStatusRequest>()
                call.respond(service.updateStatus(call.currentUser(), call.parameters["id"]!!, request))
            }
        }
    }
}
