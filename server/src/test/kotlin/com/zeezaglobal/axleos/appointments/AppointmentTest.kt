package com.zeezaglobal.axleos.appointments

import com.zeezaglobal.axleos.FakeEmail
import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.AppointmentDto
import com.zeezaglobal.axleos.api.AppointmentStatus
import com.zeezaglobal.axleos.api.BookAppointmentRequest
import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UpdateAppointmentRequest
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.api.dateOfEpochDay
import com.zeezaglobal.axleos.api.epochDayOf
import com.zeezaglobal.axleos.api.formatAppointmentDate
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.createUser
import com.zeezaglobal.axleos.login
import com.zeezaglobal.axleos.signUpCustomer
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AppointmentTest {

    private suspend inline fun <reified T> HttpClient.postJson(path: String, body: T, token: String): HttpResponse =
        post(path) {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private fun inDays(days: Long): String = LocalDate.now(ZoneOffset.UTC).plusDays(days).toString()

    @Test
    fun customerBooksTheNextServiceAndTheWorkshopConfirmsIt() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            val owner = client.post("/auth/register") {
                contentType(ContentType.Application.Json)
                setBody(RegisterRequest("Owner", "owner@a.test", PASSWORD, "Axle Motors"))
            }.body<TokenResponse>()
            val branchId = owner.user.branchIds.single()
            client.createUser(owner.accessToken, "desk@a.test", Role.FRONT_DESK, listOf(branchId))
            client.createUser(owner.accessToken, "staff@a.test", Role.STAFF, listOf(branchId))
            val customer = client.postJson("/customers", CreateCustomerRequest(branchId, "Anu", "98470 12345", "anu@mail.test"), owner.accessToken)
                .body<CustomerDto>()
            val vehicle = client.postJson("/vehicles", CreateVehicleRequest(customer.id, "KL07AB1234", "Maruti", "Swift"), owner.accessToken)
                .body<VehicleDto>()
            val anu = client.signUpCustomer(mail, "anu@mail.test").accessToken
            val stranger = client.signUpCustomer(mail, "someone@mail.test", "Sam").accessToken
            val desk = client.login("desk@a.test").accessToken
            val staff = client.login("staff@a.test").accessToken
            val date = inDays(3)

            // Bad requests: past day, odd time, someone else's vehicle.
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, inDays(-5), "10:00"), anu).status)
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, date, "10:15"), anu).status)
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, inDays(200), "10:00"), anu).status)
            assertEquals(HttpStatusCode.NotFound, client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, date, "10:00"), stranger).status)

            // Anu books, and can't book a second one for the same vehicle.
            val booked = client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, date, "10:30", "Oil change"), anu)
            assertEquals(HttpStatusCode.Created, booked.status, booked.bodyAsText())
            val appointment = booked.body<AppointmentDto>()
            assertEquals(AppointmentStatus.REQUESTED, appointment.status)
            assertEquals("KL07AB1234", appointment.registrationNumber)
            assertEquals("Axle Motors", appointment.workshopName)
            assertEquals(HttpStatusCode.Conflict, client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, inDays(4), "11:00"), anu).status)
            assertEquals(listOf(appointment.id), client.get("/customer/appointments") { bearerAuth(anu) }.body<List<AppointmentDto>>().map { it.id })
            assertEquals(emptyList(), client.get("/customer/appointments") { bearerAuth(stranger) }.body<List<AppointmentDto>>())

            // The front desk sees it; staff can see but not confirm.
            assertEquals(listOf(appointment.id), client.get("/appointments") { bearerAuth(desk) }.body<List<AppointmentDto>>().map { it.id })
            assertEquals(HttpStatusCode.Forbidden, client.postJson("/appointments/${appointment.id}/status", UpdateAppointmentRequest(AppointmentStatus.CONFIRMED), staff).status)
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/appointments/${appointment.id}/status", UpdateAppointmentRequest(AppointmentStatus.CANCELLED), desk).status)

            val confirmed = client.postJson("/appointments/${appointment.id}/status", UpdateAppointmentRequest(AppointmentStatus.CONFIRMED, "Bring the service book"), desk)
            assertEquals(HttpStatusCode.OK, confirmed.status, confirmed.bodyAsText())
            assertEquals(AppointmentStatus.CONFIRMED, confirmed.body<AppointmentDto>().status)
            val inbox = client.get("/customer/notifications") { bearerAuth(anu) }.body<List<CustomerNotificationDto>>()
            val message = inbox.first()
            assertTrue("KL07AB1234" in message.title, message.title)
            assertTrue(formatAppointmentDate(date) in message.body && "service book" in message.body, message.body)

            // Anu cancels; then a new booking is allowed, and the cancelled one can't be confirmed.
            val cancelled = client.post("/customer/appointments/${appointment.id}/cancel") { bearerAuth(anu) }
            assertEquals(AppointmentStatus.CANCELLED, cancelled.body<AppointmentDto>().status)
            assertEquals(HttpStatusCode.Conflict, client.postJson("/appointments/${appointment.id}/status", UpdateAppointmentRequest(AppointmentStatus.DECLINED), desk).status)
            assertEquals(HttpStatusCode.Created, client.postJson("/customer/appointments", BookAppointmentRequest(vehicle.id, inDays(5), "14:00"), anu).status)
        }
    }

    @Test
    fun datesRoundTrip() {
        for (date in listOf("1970-01-01", "2000-02-29", "2026-12-31", "2028-03-01")) {
            assertEquals(date, dateOfEpochDay(epochDayOf(date)!!))
            assertEquals(LocalDate.parse(date).toEpochDay(), epochDayOf(date))
        }
        assertEquals(null, epochDayOf("2026-02-30"))
        assertEquals("Thu, 10 Dec 2026", formatAppointmentDate("2026-12-10"))
    }
}
