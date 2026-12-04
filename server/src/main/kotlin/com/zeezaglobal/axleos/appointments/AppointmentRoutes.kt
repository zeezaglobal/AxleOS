package com.zeezaglobal.axleos.appointments

import com.zeezaglobal.axleos.api.BookAppointmentRequest
import com.zeezaglobal.axleos.api.UpdateAppointmentRequest
import com.zeezaglobal.axleos.auth.CUSTOMER_AUTH
import com.zeezaglobal.axleos.auth.JWT_AUTH
import com.zeezaglobal.axleos.auth.currentCustomer
import com.zeezaglobal.axleos.auth.currentUser
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.receive
import io.ktor.server.response.respond
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * Customer app (customer token):
 * GET  /customer/appointments                       upcoming appointments on the customer's vehicles
 * POST /customer/appointments  {vehicleId, date, time, note}   ask for a service slot (201)
 * POST /customer/appointments/{id}/cancel
 *
 * Staff (staff token):
 * GET  /appointments?branchId=...                   upcoming appointments (VEHICLE_READ)
 * POST /appointments/{id}/status  {status, note}    CONFIRMED or DECLINED; tells the customer (JOB_ASSIGN)
 */
fun Route.appointmentRoutes(service: AppointmentService) {
    authenticate(CUSTOMER_AUTH) {
        route("/customer/appointments") {
            get { call.respond(service.customerAppointments(call.currentCustomer())) }
            post { call.respond(HttpStatusCode.Created, service.book(call.currentCustomer(), call.receive<BookAppointmentRequest>())) }
            post("/{id}/cancel") { call.respond(service.cancel(call.currentCustomer(), call.parameters["id"]!!)) }
        }
    }
    authenticate(JWT_AUTH) {
        route("/appointments") {
            get { call.respond(service.list(call.currentUser(), call.request.queryParameters["branchId"])) }
            post("/{id}/status") {
                call.respond(service.update(call.currentUser(), call.parameters["id"]!!, call.receive<UpdateAppointmentRequest>()))
            }
        }
    }
}
