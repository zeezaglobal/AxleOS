package com.zeezaglobal.axleos.plugins

import com.zeezaglobal.axleos.api.ErrorResponse
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.BadRequestException
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond

/** Throw these from services; they become JSON error responses. */
sealed class ApiException(val status: HttpStatusCode, val code: String, message: String) : RuntimeException(message)

class BadRequest(message: String) : ApiException(HttpStatusCode.BadRequest, "bad_request", message)
class Unauthorized(message: String = "Authentication required") :
    ApiException(HttpStatusCode.Unauthorized, "unauthorized", message)
class Forbidden(message: String = "You don't have permission to do this") :
    ApiException(HttpStatusCode.Forbidden, "forbidden", message)
class NotFound(message: String = "Not found") : ApiException(HttpStatusCode.NotFound, "not_found", message)
class Conflict(message: String) : ApiException(HttpStatusCode.Conflict, "conflict", message)
class PayloadTooLarge(message: String) : ApiException(HttpStatusCode.PayloadTooLarge, "payload_too_large", message)
class TooManyRequests(message: String) : ApiException(HttpStatusCode.TooManyRequests, "too_many_requests", message)
class ServiceUnavailable(message: String) : ApiException(HttpStatusCode.ServiceUnavailable, "service_unavailable", message)

/** The password was right but the address isn't confirmed yet; the app then asks for the emailed code. */
class EmailNotVerified : ApiException(HttpStatusCode.Forbidden, EMAIL_NOT_VERIFIED, "Confirm your email first: we've sent you a code")

const val EMAIL_NOT_VERIFIED = "email_not_verified"

fun Application.configureErrorHandling() {
    install(StatusPages) {
        exception<ApiException> { call, e ->
            call.respond(e.status, ErrorResponse(e.code, e.message ?: e.code))
        }
        exception<BadRequestException> { call, _ ->
            call.respond(HttpStatusCode.BadRequest, ErrorResponse("bad_request", "Malformed request body"))
        }
        exception<Throwable> { call, e ->
            call.application.log.error("Unhandled error", e)
            call.respond(HttpStatusCode.InternalServerError, ErrorResponse("internal_error", "Something went wrong"))
        }
    }
}
