package com.zeezaglobal.axleos.jobs

import com.zeezaglobal.axleos.api.AssignJobRequest
import com.zeezaglobal.axleos.api.LinkQuoteResponseRequest
import com.zeezaglobal.axleos.api.QuoteResponseRequest
import com.zeezaglobal.axleos.api.SendQuoteRequest
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.auth.CUSTOMER_AUTH
import com.zeezaglobal.axleos.auth.JWT_AUTH
import com.zeezaglobal.axleos.auth.currentCustomer
import com.zeezaglobal.axleos.auth.currentUser
import com.zeezaglobal.axleos.plugins.BadRequest
import io.ktor.http.HttpStatusCode
import io.ktor.server.auth.authenticate
import io.ktor.server.request.contentType
import io.ktor.server.request.receive
import io.ktor.server.request.receiveChannel
import io.ktor.server.response.respond
import io.ktor.server.response.respondFile
import io.ktor.server.routing.Route
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.route

/**
 * Staff (staff token):
 * GET  /jobs?branchId=...                     jobs the caller can see
 * POST /jobs  {vehicleId, mechanicId}         assign a mechanic (JOB_ASSIGN)
 * GET  /jobs/mechanics?branchId=...           mechanics the caller can assign (JOB_ASSIGN)
 *
 * Mechanic app (staff token, JOB_WORK, own jobs only):
 * GET  /mechanic/jobs, /mechanic/jobs/{id}
 * POST /mechanic/jobs/{id}/videos?kind=INTRO|INSPECTION|FINAL   raw video body (Content-Type video/mp4...)
 * POST /mechanic/jobs/{id}/introduce          send the intro: customer gets the link
 * POST /mechanic/jobs/{id}/quote  {items, note}
 * POST /mechanic/jobs/{id}/complete           send the final video and close the job
 *
 * Customer app (customer token):
 * GET  /customer/jobs
 * POST /customer/jobs/{id}/quote  {accept, comment}
 *
 * Link page (no sign-in; the token in the link is the key):
 * GET  /public/jobs/{token}
 * POST /public/jobs/{token}/request-code      texts a code to the customer's number (204)
 * POST /public/jobs/{token}/quote  {code, accept, comment}
 * GET  /public/jobs/{token}/videos/{videoId}  the video file (supports range requests for players)
 */
fun Route.jobRoutes(service: JobService) {
    authenticate(JWT_AUTH) {
        route("/jobs") {
            get { call.respond(service.list(call.currentUser(), call.request.queryParameters["branchId"])) }
            post { call.respond(service.assign(call.currentUser(), call.receive<AssignJobRequest>())) }
            get("/mechanics") { call.respond(service.mechanics(call.currentUser(), call.request.queryParameters["branchId"])) }
        }
        route("/mechanic/jobs") {
            get { call.respond(service.mechanicJobs(call.currentUser())) }
            route("/{id}") {
                get { call.respond(service.mechanicJob(call.currentUser(), call.parameters["id"]!!)) }
                post("/videos") {
                    val kind = call.request.queryParameters["kind"]
                        ?.let { name -> VideoKind.entries.firstOrNull { it.name == name } }
                        ?: throw BadRequest("kind must be INTRO, INSPECTION or FINAL")
                    val video = service.uploadVideo(
                        call.currentUser(), call.parameters["id"]!!, kind, call.request.contentType().toString(), call.receiveChannel(),
                    )
                    call.respond(HttpStatusCode.Created, video)
                }
                post("/introduce") { call.respond(service.introduce(call.currentUser(), call.parameters["id"]!!)) }
                post("/quote") {
                    call.respond(service.sendQuote(call.currentUser(), call.parameters["id"]!!, call.receive<SendQuoteRequest>()))
                }
                post("/complete") { call.respond(service.complete(call.currentUser(), call.parameters["id"]!!)) }
            }
        }
    }
    authenticate(CUSTOMER_AUTH) {
        route("/customer/jobs") {
            get { call.respond(service.customerJobs(call.currentCustomer().email)) }
            post("/{id}/quote") {
                val request = call.receive<QuoteResponseRequest>()
                call.respond(service.respondAsCustomer(call.currentCustomer().email, call.parameters["id"]!!, request))
            }
        }
    }
    route("/public/jobs/{token}") {
        get { call.respond(service.linkView(call.parameters["token"]!!)) }
        post("/request-code") {
            service.linkRequestCode(call.parameters["token"]!!)
            call.respond(HttpStatusCode.NoContent)
        }
        post("/quote") { call.respond(service.linkRespond(call.parameters["token"]!!, call.receive<LinkQuoteResponseRequest>())) }
        get("/videos/{videoId}") {
            call.respondFile(service.videoFile(call.parameters["token"]!!, call.parameters["videoId"]!!))
        }
    }
}
