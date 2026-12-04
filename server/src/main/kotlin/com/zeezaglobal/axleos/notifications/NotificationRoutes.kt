package com.zeezaglobal.axleos.notifications

import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.api.SendAnnouncementRequest
import com.zeezaglobal.axleos.api.UnregisterDeviceRequest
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
 * POST /customer/devices                 {token, platform}  register this phone for push (204)
 * POST /customer/devices/remove          {token}            on sign-out (204)
 * GET  /customer/notifications           inbox, newest first
 * POST /customer/notifications/read      mark everything read (204)
 *
 * Staff (staff token):
 * POST /staff/devices                    {token, platform}  the mechanic app registers for push (204)
 * POST /staff/devices/remove             {token}            on sign-out (204)
 * POST /notifications/announcements      {title, body, branchId?}  needs NOTIFICATION_SEND
 */
fun Route.notificationRoutes(service: NotificationService) {
    authenticate(CUSTOMER_AUTH) {
        route("/customer") {
            post("/devices") {
                service.registerDevice(call.currentCustomer().email, call.receive<RegisterDeviceRequest>())
                call.respond(HttpStatusCode.NoContent)
            }
            post("/devices/remove") {
                service.unregisterDevice(call.currentCustomer().email, call.receive<UnregisterDeviceRequest>().token)
                call.respond(HttpStatusCode.NoContent)
            }
            get("/notifications") {
                call.respond(service.inbox(call.currentCustomer().email))
            }
            post("/notifications/read") {
                service.markAllRead(call.currentCustomer().email)
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }
    authenticate(JWT_AUTH) {
        // Staff apps (the mechanic app) register for pushes like the customer app does.
        post("/staff/devices") {
            service.registerStaffDevice(call.currentUser().id, call.receive<RegisterDeviceRequest>().token)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/staff/devices/remove") {
            service.unregisterStaffDevice(call.currentUser().id, call.receive<UnregisterDeviceRequest>().token)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/notifications/announcements") {
            call.respond(service.announce(call.currentUser(), call.receive<SendAnnouncementRequest>()))
        }
    }
}
