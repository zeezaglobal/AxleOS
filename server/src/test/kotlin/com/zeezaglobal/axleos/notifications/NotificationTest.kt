package com.zeezaglobal.axleos.notifications

import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.AnnouncementResult
import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.CustomerTokenResponse
import com.zeezaglobal.axleos.api.DevicePlatform
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.RequestCodeRequest
import com.zeezaglobal.axleos.api.SendAnnouncementRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UnregisterDeviceRequest
import com.zeezaglobal.axleos.api.UpdateVehicleStatusRequest
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.api.VehicleStatus
import com.zeezaglobal.axleos.api.VerifyCodeRequest
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.createUser
import com.zeezaglobal.axleos.customerapp.FakeSms
import com.zeezaglobal.axleos.login
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Records pushes instead of sending them; tokens in [dead] report as uninstalled. */
private class FakePush(val dead: Set<String> = emptySet()) : PushSender {
    val sent = mutableListOf<Pair<List<String>, PushMessage>>()
    override suspend fun send(tokens: List<String>, message: PushMessage): Set<String> {
        sent += tokens to message
        return tokens.filter { it in dead }.toSet()
    }
}

class NotificationTest {

    private suspend inline fun <reified T> HttpClient.postJson(path: String, body: T, token: String? = null): HttpResponse =
        post(path) {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun HttpClient.setStatus(token: String, vehicleId: String, status: VehicleStatus, note: String = ""): HttpResponse =
        patch("/vehicles/$vehicleId/status") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(UpdateVehicleStatusRequest(status, note))
        }

    private class Workshop(val owner: TokenResponse, val branchId: String, val vehicle: VehicleDto)

    /** "Axle Motors" with customer Anu (98470 12345) and her Swift. */
    private suspend fun HttpClient.workshop(email: String = "owner@a.test", name: String = "Axle Motors", phone: String = "98470 12345"): Workshop {
        val owner = postJson("/auth/register", RegisterRequest("Owner", email, PASSWORD, name)).body<TokenResponse>()
        val branchId = owner.user.branchIds.single()
        val customer = postJson("/customers", CreateCustomerRequest(branchId, "Anu", phone), owner.accessToken).body<CustomerDto>()
        val vehicle = postJson("/vehicles", CreateVehicleRequest(customer.id, "KL07AB1234", "Maruti", "Swift", 2019), owner.accessToken).body<VehicleDto>()
        return Workshop(owner, branchId, vehicle)
    }

    private suspend fun HttpClient.customer(sms: FakeSms, phone: String): String {
        postJson("/customer-auth/request-code", RequestCodeRequest(phone))
        return postJson("/customer-auth/verify", VerifyCodeRequest(phone, sms.codes.values.last())).body<CustomerTokenResponse>().accessToken
    }

    private suspend fun HttpClient.inbox(token: String) =
        get("/customer/notifications") { bearerAuth(token) }.body<List<CustomerNotificationDto>>()

    @Test
    fun statusChangeIsPushedToTheOwnersPhonesAndSavedInTheirInbox() {
        val sms = FakeSms()
        val push = FakePush()
        authTest(sms = sms, push = push) { client ->
            val shop = client.workshop()
            assertEquals(VehicleStatus.CHECKED_IN, shop.vehicle.status)
            val anu = client.customer(sms, "9847012345")
            assertEquals(HttpStatusCode.NoContent, client.postJson("/customer/devices", RegisterDeviceRequest("anu-phone", DevicePlatform.ANDROID), anu).status)
            assertEquals(HttpStatusCode.NoContent, client.postJson("/customer/devices", RegisterDeviceRequest("anu-ipad", DevicePlatform.IOS), anu).status)

            val response = client.setStatus(shop.owner.accessToken, shop.vehicle.id, VehicleStatus.READY, "Paid in full")
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertEquals(VehicleStatus.READY, response.body<VehicleDto>().status)

            val (tokens, message) = push.sent.single()
            assertEquals(setOf("anu-phone", "anu-ipad"), tokens.toSet())
            assertEquals("KL07AB1234 · Ready for pickup", message.title)
            assertTrue("Paid in full" in message.body && "Axle Motors" in message.body, message.body)
            assertEquals(PushChannels.VEHICLE_STATUS, message.channel)
            assertEquals(shop.vehicle.id, message.data["vehicleId"])

            val car = client.get("/customer/vehicles") { bearerAuth(anu) }.body<List<MyVehicleDto>>().single()
            assertEquals(VehicleStatus.READY, car.status)
            assertEquals("Paid in full", car.statusNote)

            val inbox = client.inbox(anu)
            assertEquals(NotificationKind.VEHICLE_STATUS, inbox.single().kind)
            assertEquals(false, inbox.single().read)
            assertEquals(HttpStatusCode.NoContent, client.post("/customer/notifications/read") { bearerAuth(anu) }.status)
            assertEquals(true, client.inbox(anu).single().read)
        }
    }

    @Test
    fun onlyRolesWithThePermissionCanUpdateStatusAndOnlyInTheirBranch() {
        val push = FakePush()
        authTest(push = push) { client ->
            val shop = client.workshop()
            val other = client.workshop("owner@b.test", "Other Garage", "9000000001")
            client.createUser(shop.owner.accessToken, "mech@a.test", Role.MECHANIC, listOf(shop.branchId))
            client.createUser(shop.owner.accessToken, "staff@a.test", Role.STAFF, listOf(shop.branchId))
            val mechanic = client.login("mech@a.test").accessToken
            val staff = client.login("staff@a.test").accessToken

            assertEquals(HttpStatusCode.OK, client.setStatus(mechanic, shop.vehicle.id, VehicleStatus.IN_SERVICE).status)
            assertEquals(HttpStatusCode.Forbidden, client.setStatus(staff, shop.vehicle.id, VehicleStatus.READY).status)
            // Another workshop's car looks missing.
            assertEquals(HttpStatusCode.NotFound, client.setStatus(mechanic, other.vehicle.id, VehicleStatus.READY).status)
            assertEquals(HttpStatusCode.BadRequest, client.setStatus(mechanic, shop.vehicle.id, VehicleStatus.READY, "x".repeat(301)).status)
            // Mechanics can't send announcements.
            assertEquals(HttpStatusCode.Forbidden, client.postJson("/notifications/announcements", SendAnnouncementRequest("Hi", "Hello"), mechanic).status)
        }
    }

    @Test
    fun announcementsReachEveryCustomerOfTheWorkshopOnly() {
        val sms = FakeSms()
        val push = FakePush(dead = setOf("old-phone"))
        authTest(sms = sms, push = push) { client ->
            val shop = client.workshop()
            client.workshop("owner@b.test", "Other Garage", "9000000001")
            val anu = client.customer(sms, "9847012345")
            val outsider = client.customer(sms, "9000000001")
            client.postJson("/customer/devices", RegisterDeviceRequest("anu-phone", DevicePlatform.ANDROID), anu)
            client.postJson("/customer/devices", RegisterDeviceRequest("old-phone", DevicePlatform.ANDROID), anu)
            client.postJson("/customer/devices", RegisterDeviceRequest("outsider-phone", DevicePlatform.IOS), outsider)

            val response = client.postJson("/notifications/announcements", SendAnnouncementRequest("Monsoon check-up", "20% off this week"), shop.owner.accessToken)
            assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
            assertEquals(AnnouncementResult(customers = 1, devices = 1), response.body<AnnouncementResult>())
            val (tokens, message) = push.sent.single()
            assertEquals(setOf("anu-phone", "old-phone"), tokens.toSet())
            assertEquals("Axle Motors: Monsoon check-up", message.title)
            assertEquals(PushChannels.ANNOUNCEMENTS, message.channel)
            assertEquals(emptyList(), client.inbox(outsider))

            // The uninstalled device was forgotten, and a signed-out one stops getting pushes.
            client.postJson("/customer/devices/remove", UnregisterDeviceRequest("anu-phone"), anu)
            client.postJson("/notifications/announcements", SendAnnouncementRequest("Again", "Hello"), shop.owner.accessToken)
            assertEquals(1, push.sent.size)
            assertEquals(2, client.inbox(anu).size)

            assertEquals(HttpStatusCode.BadRequest, client.postJson("/notifications/announcements", SendAnnouncementRequest(" ", "x"), shop.owner.accessToken).status)
        }
    }
}
