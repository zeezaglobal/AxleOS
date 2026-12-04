package com.zeezaglobal.axleos.customers

import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.CustomerLoginRequest
import com.zeezaglobal.axleos.api.ResetPasswordRequest
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UpdateCustomerRequest
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.createUser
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

class CustomerVehicleTest {

    private suspend fun HttpClient.signUp(email: String, branch: String): TokenResponse {
        val response = post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(name = "Owner", email = email, password = PASSWORD, branchName = branch))
        }
        assertEquals(HttpStatusCode.Created, response.status, response.bodyAsText())
        return response.body()
    }

    private suspend fun HttpClient.addCustomer(token: String, request: CreateCustomerRequest): HttpResponse =
        post("/customers") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }

    private suspend fun HttpClient.addVehicle(token: String, request: CreateVehicleRequest): HttpResponse =
        post("/vehicles") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(request)
        }

    @Test
    fun ownerAddsCustomersAndVehicles() = authTest { client ->
        val owner = client.signUp("owner@a.test", "Shop A")
        val branchId = owner.user.branchIds.single()

        val created = client.addCustomer(owner.accessToken, CreateCustomerRequest(branchId, "Anu", "+91 98470-12345", "anu@mail.test"))
        assertEquals(HttpStatusCode.Created, created.status, created.bodyAsText())
        val customer = created.body<CustomerDto>()
        assertEquals("+919847012345", customer.phone)

        val vehicleResponse = client.addVehicle(
            owner.accessToken,
            CreateVehicleRequest(customer.id, "kl-07 ab 1234", "Maruti", "Swift", 2019, "Red"),
        )
        assertEquals(HttpStatusCode.Created, vehicleResponse.status, vehicleResponse.bodyAsText())
        val vehicle = vehicleResponse.body<VehicleDto>()
        assertEquals("KL07AB1234", vehicle.registrationNumber)
        assertEquals(branchId, vehicle.branchId)
        assertEquals("Anu", vehicle.customerName)
        assertEquals("anu@mail.test", vehicle.customerEmail)

        // The desk can fix the email later.
        val updated = client.patch("/customers/${customer.id}") {
            bearerAuth(owner.accessToken)
            contentType(ContentType.Application.Json)
            setBody(UpdateCustomerRequest(email = " Anu.K@Mail.test "))
        }
        assertEquals(HttpStatusCode.OK, updated.status, updated.bodyAsText())
        assertEquals("anu.k@mail.test", updated.body<CustomerDto>().email)
        assertEquals("+919847012345", updated.body<CustomerDto>().phone)

        val customers = client.get("/customers?branchId=$branchId") { bearerAuth(owner.accessToken) }.body<List<CustomerDto>>()
        assertEquals(listOf(1), customers.map { it.vehicleCount })
        val vehicles = client.get("/vehicles?customerId=${customer.id}") { bearerAuth(owner.accessToken) }.body<List<VehicleDto>>()
        assertEquals(listOf("KL07AB1234"), vehicles.map { it.registrationNumber })
    }

    @Test
    fun duplicatesAndBadInputAreRejected() = authTest { client ->
        val owner = client.signUp("owner@a.test", "Shop A")
        val token = owner.accessToken
        val branchId = owner.user.branchIds.single()
        val customer = client.addCustomer(token, CreateCustomerRequest(branchId, "Anu", "9847012345", "anu@mail.test")).body<CustomerDto>()

        assertEquals(HttpStatusCode.Conflict, client.addCustomer(token, CreateCustomerRequest(branchId, "Anu 2", "98470 12345", "anu@mail.test")).status)
        assertEquals(HttpStatusCode.BadRequest, client.addCustomer(token, CreateCustomerRequest(branchId, "Bad", "12")).status)
        // The email is optional (they can sign in with their number), but must be valid when given.
        assertEquals(HttpStatusCode.Created, client.addCustomer(token, CreateCustomerRequest(branchId, "No Mail", "9847000001")).status)
        assertEquals(HttpStatusCode.BadRequest, client.addCustomer(token, CreateCustomerRequest(branchId, "Bad Mail", "9847000002", "not-an-email")).status)
        assertEquals(HttpStatusCode.BadRequest, client.addCustomer(token, CreateCustomerRequest(branchId, "", "9847000000")).status)

        client.addVehicle(token, CreateVehicleRequest(customer.id, "KL07AB1234", "Honda", "City"))
        assertEquals(HttpStatusCode.Conflict, client.addVehicle(token, CreateVehicleRequest(customer.id, "kl 07 ab 1234", "Honda", "City")).status)
        assertEquals(HttpStatusCode.BadRequest, client.addVehicle(token, CreateVehicleRequest(customer.id, "KL07XY1", "", "City")).status)
        assertEquals(HttpStatusCode.BadRequest, client.addVehicle(token, CreateVehicleRequest(customer.id, "KL07XY1", "Honda", "City", year = 1800)).status)
    }

    @Test
    fun otherWorkshopsCantSeeOrUseYourCustomers() = authTest { client ->
        val a = client.signUp("owner@a.test", "Shop A")
        val b = client.signUp("owner@b.test", "Shop B")
        val aBranch = a.user.branchIds.single()
        val customer = client.addCustomer(a.accessToken, CreateCustomerRequest(aBranch, "Anu", "9847012345", "anu@mail.test")).body<CustomerDto>()

        assertEquals(HttpStatusCode.NotFound, client.get("/customers/${customer.id}") { bearerAuth(b.accessToken) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/customers?branchId=$aBranch") { bearerAuth(b.accessToken) }.status)
        assertEquals(HttpStatusCode.NotFound, client.addCustomer(b.accessToken, CreateCustomerRequest(aBranch, "X", "9847000000")).status)
        assertEquals(HttpStatusCode.NotFound, client.addVehicle(b.accessToken, CreateVehicleRequest(customer.id, "KL01A1", "Tata", "Nexon")).status)
        val seen = client.get("/customers") { bearerAuth(b.accessToken) }.body<List<CustomerDto>>()
        assertEquals(emptyList(), seen)
    }

    @Test
    fun frontDeskCanAddButMechanicsCanOnlyLook() = authTest { client ->
        val owner = client.signUp("owner@a.test", "Shop A")
        val branchIds = owner.user.branchIds
        client.createUser(owner.accessToken, "desk@a.test", Role.FRONT_DESK, branchIds)
        client.createUser(owner.accessToken, "mech@a.test", Role.MECHANIC, branchIds)
        val desk = client.login("desk@a.test").accessToken
        val mechanic = client.login("mech@a.test").accessToken

        val customer = client.addCustomer(desk, CreateCustomerRequest(branchIds.single(), "Anu", "9847012345", "anu@mail.test"))
        assertEquals(HttpStatusCode.Created, customer.status)
        val customerId = customer.body<CustomerDto>().id

        assertEquals(HttpStatusCode.Forbidden, client.addCustomer(mechanic, CreateCustomerRequest(branchIds.single(), "B", "9847000000")).status)
        assertEquals(HttpStatusCode.Forbidden, client.addVehicle(mechanic, CreateVehicleRequest(customerId, "KL01A1", "Tata", "Nexon")).status)
        assertEquals(HttpStatusCode.OK, client.get("/vehicles") { bearerAuth(mechanic) }.status)
        assertEquals(1, client.get("/customers") { bearerAuth(mechanic) }.body<List<CustomerDto>>().size)
    }
    private suspend fun HttpClient.setCustomerPassword(token: String, customerId: String, password: String): HttpResponse =
        post("/customers/$customerId/password") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(ResetPasswordRequest(password))
        }

    private suspend fun HttpClient.customerLogin(email: String, password: String): HttpResponse =
        post("/customer-auth/login") {
            contentType(ContentType.Application.Json)
            setBody(CustomerLoginRequest(email, password))
        }

    @Test
    fun ownerAndManagerSetCustomerAppPassword() = authTest { client ->
        val owner = client.signUp("owner@a.test", "Shop A")
        val branchId = owner.user.branchIds.single()
        val anu = client.addCustomer(owner.accessToken, CreateCustomerRequest(branchId, "Anu", "9847012345", "anu@mail.test")).body<CustomerDto>()
        val noEmail = client.addCustomer(owner.accessToken, CreateCustomerRequest(branchId, "Biju", "9847012346", "")).body<CustomerDto>()

        // No app account yet: the owner's password creates one they can sign in with straight away.
        assertEquals(HttpStatusCode.NoContent, client.setCustomerPassword(owner.accessToken, anu.id, "first-pass-1").status)
        assertEquals(HttpStatusCode.OK, client.customerLogin("anu@mail.test", "first-pass-1").status)

        // A manager changes it; the old one stops working.
        client.createUser(owner.accessToken, "manager@a.test", Role.BRANCH_MANAGER, listOf(branchId))
        val manager = client.login("manager@a.test").accessToken
        assertEquals(HttpStatusCode.NoContent, client.setCustomerPassword(manager, anu.id, "second-pass-2").status)
        assertEquals(HttpStatusCode.Unauthorized, client.customerLogin("anu@mail.test", "first-pass-1").status)
        assertEquals(HttpStatusCode.OK, client.customerLogin("anu@mail.test", "second-pass-2").status)

        // Front desk can't; a customer without an email can't get one; other shops can't reach them.
        client.createUser(owner.accessToken, "desk@a.test", Role.FRONT_DESK, listOf(branchId))
        assertEquals(HttpStatusCode.Forbidden, client.setCustomerPassword(client.login("desk@a.test").accessToken, anu.id, "third-pass-3").status)
        assertEquals(HttpStatusCode.BadRequest, client.setCustomerPassword(owner.accessToken, noEmail.id, "third-pass-3").status)
        val other = client.signUp("owner@b.test", "Shop B")
        assertEquals(HttpStatusCode.NotFound, client.setCustomerPassword(other.accessToken, anu.id, "third-pass-3").status)
    }
}
