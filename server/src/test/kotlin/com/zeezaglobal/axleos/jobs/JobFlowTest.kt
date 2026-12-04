package com.zeezaglobal.axleos.jobs

import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.AssignJobRequest
import com.zeezaglobal.axleos.api.CreateCustomerRequest
import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.JobDto
import com.zeezaglobal.axleos.api.JobStage
import com.zeezaglobal.axleos.api.JobVideoDto
import com.zeezaglobal.axleos.api.LinkQuoteResponseRequest
import com.zeezaglobal.axleos.api.MechanicOption
import com.zeezaglobal.axleos.api.MyVehicleDto
import com.zeezaglobal.axleos.api.QuoteItem
import com.zeezaglobal.axleos.api.QuoteResponseRequest
import com.zeezaglobal.axleos.api.QuoteStatus
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.SendQuoteRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.api.VehicleStatus
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.api.formatRupees
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.createUser
import com.zeezaglobal.axleos.FakeEmail
import com.zeezaglobal.axleos.signUpCustomer
import com.zeezaglobal.axleos.login
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsBytes
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JobFlowTest {

    private suspend inline fun <reified T> HttpClient.postJson(path: String, body: T, token: String? = null): HttpResponse =
        post(path) {
            token?.let { bearerAuth(it) }
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun HttpClient.action(token: String, jobId: String, step: String): HttpResponse =
        post("/mechanic/jobs/$jobId/$step") { bearerAuth(token) }

    private suspend fun HttpClient.upload(token: String, jobId: String, kind: VideoKind, bytes: ByteArray = VIDEO, type: ContentType = MP4) =
        post("/mechanic/jobs/$jobId/videos?kind=${kind.name}") {
            bearerAuth(token)
            contentType(type)
            setBody(bytes)
        }

    private class Shop(val owner: String, val desk: String, val mechanic: String, val mechanicId: String, val vehicle: VehicleDto)

    /** Axle Motors with front desk, mechanic Ravi, and customer Anu's Swift. */
    private suspend fun HttpClient.shop(
        email: String = "owner@a.test",
        name: String = "Axle Motors",
        phone: String = "98470 12345",
        customerEmail: String = "anu@mail.test",
    ): Shop {
        val owner = postJson("/auth/register", RegisterRequest("Owner", email, PASSWORD, name)).body<TokenResponse>()
        val branchId = owner.user.branchIds.single()
        val domain = email.substringAfter("@")
        createUser(owner.accessToken, "desk@$domain", Role.FRONT_DESK, listOf(branchId))
        val mechanic = createUser(owner.accessToken, "ravi@$domain", Role.MECHANIC, listOf(branchId))
        val customer = postJson("/customers", CreateCustomerRequest(branchId, "Anu", phone, customerEmail), owner.accessToken).body<CustomerDto>()
        val vehicle = postJson("/vehicles", CreateVehicleRequest(customer.id, "KL07AB1234", "Maruti", "Swift", 2019), owner.accessToken).body<VehicleDto>()
        return Shop(owner.accessToken, login("desk@$domain").accessToken, login("ravi@$domain").accessToken, mechanic.id, vehicle)
    }

    private suspend fun HttpClient.assign(shop: Shop): JobDto {
        val response = postJson("/jobs", AssignJobRequest(shop.vehicle.id, shop.mechanicId), shop.desk)
        assertEquals(HttpStatusCode.OK, response.status, response.bodyAsText())
        return response.body()
    }

    @Test
    fun mechanicIntroducesQuotesAndFinishesWhileTheCustomerFollowsAlong() {
        val mail = FakeEmail()
        authTest(email = mail) { client ->
            val shop = client.shop()
            val job = client.assign(shop)
            assertEquals(JobStage.ASSIGNED, job.stage)
            assertTrue(job.customerLink.startsWith("https://app.test/v/"), job.customerLink)
            val token = job.customerLink.substringAfterLast("/")

            // The mechanic sees it, and can't skip ahead.
            assertEquals(listOf(job.id), client.get("/mechanic/jobs") { bearerAuth(shop.mechanic) }.body<List<JobDto>>().map { it.id })
            assertEquals(HttpStatusCode.Conflict, client.action(shop.mechanic, job.id, "introduce").status)
            assertEquals(HttpStatusCode.Conflict, client.upload(shop.mechanic, job.id, VideoKind.FINAL).status)

            // 1. Introduction: the customer gets the link by email.
            val intro = client.upload(shop.mechanic, job.id, VideoKind.INTRO)
            assertEquals(HttpStatusCode.Created, intro.status, intro.bodyAsText())
            assertEquals(false, intro.body<JobVideoDto>().sent)
            assertEquals(JobStage.INTRODUCED, client.action(shop.mechanic, job.id, "introduce").body<JobDto>().stage)
            val (to, _, text) = mail.messages.last()
            assertEquals("anu@mail.test", to)
            assertTrue(job.customerLink in text && "ravi" in text, text)

            // The link page shows the video, which streams in ranges.
            val page = client.get("/public/jobs/$token").body<CustomerJobView>()
            assertEquals(listOf(VideoKind.INTRO), page.videos.map { it.kind })
            assertEquals("an•••@mail.test", page.maskedEmail)
            val video = client.get(page.videos.single().url)
            assertContentEquals(VIDEO, video.bodyAsBytes())
            val range = client.get(page.videos.single().url) { header(HttpHeaders.Range, "bytes=0-9") }
            assertEquals(HttpStatusCode.PartialContent, range.status)
            assertEquals(10, range.bodyAsBytes().size)

            // 2. Inspection video and quote.
            val quote = SendQuoteRequest(listOf(QuoteItem("Brake pads", 250_000), QuoteItem("Labour", 80_000)), "Front pads worn out")
            assertEquals(HttpStatusCode.Conflict, client.postJson("/mechanic/jobs/${job.id}/quote", quote, shop.mechanic).status)
            client.upload(shop.mechanic, job.id, VideoKind.INSPECTION)
            val quoted = client.postJson("/mechanic/jobs/${job.id}/quote", quote, shop.mechanic)
            assertEquals(HttpStatusCode.OK, quoted.status, quoted.bodyAsText())
            assertEquals(JobStage.QUOTE_SENT, quoted.body<JobDto>().stage)
            val (_, subject, _) = mail.messages.last()
            assertTrue(formatRupees(330_000) in subject, subject)

            // 3. The customer asks for changes in the app...
            val anu = client.signUpCustomer(mail, "anu@mail.test").accessToken
            val mine = client.get("/customer/jobs") { bearerAuth(anu) }.body<List<CustomerJobView>>().single()
            assertEquals(330_000, mine.quote!!.total)
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/customer/jobs/${job.id}/quote", QuoteResponseRequest(false), anu).status)
            val asked = client.postJson("/customer/jobs/${job.id}/quote", QuoteResponseRequest(false, "Skip the labour charge?"), anu)
            assertEquals(JobStage.CHANGES_REQUESTED, asked.body<CustomerJobView>().stage)
            // The vehicle card stops saying the quote is waiting for approval.
            val askedCar = client.get("/customer/vehicles") { bearerAuth(anu) }.body<List<MyVehicleDto>>().single()
            assertEquals(JobService.CHANGES_REQUESTED_NOTE, askedCar.statusNote)

            // ...the mechanic sends a new version, and the customer accepts it from the link page with an emailed code.
            client.postJson("/mechanic/jobs/${job.id}/quote", SendQuoteRequest(listOf(QuoteItem("Brake pads", 250_000))), shop.mechanic)
            val staffView = client.get("/mechanic/jobs/${job.id}") { bearerAuth(shop.mechanic) }.body<JobDto>()
            assertEquals(listOf(QuoteStatus.PENDING, QuoteStatus.CHANGES_REQUESTED), staffView.quotes.map { it.status })
            assertEquals("Skip the labour charge?", staffView.quotes[1].customerComment)

            assertEquals(HttpStatusCode.NoContent, client.post("/public/jobs/$token/request-code").status)
            val wrong = client.postJson("/public/jobs/$token/quote", LinkQuoteResponseRequest("000000".takeIf { it != mail.codes["anu@mail.test"] } ?: "111111", accept = true))
            assertEquals(HttpStatusCode.Unauthorized, wrong.status)
            val accepted = client.postJson("/public/jobs/$token/quote", LinkQuoteResponseRequest(mail.codes.getValue("anu@mail.test"), accept = true))
            assertEquals(HttpStatusCode.OK, accepted.status, accepted.bodyAsText())
            assertEquals(JobStage.QUOTE_ACCEPTED, accepted.body<CustomerJobView>().stage)
            assertEquals(2, accepted.body<CustomerJobView>().quote!!.version)

            // 4. Final video closes the job and the car is ready.
            assertEquals(HttpStatusCode.Conflict, client.action(shop.mechanic, job.id, "complete").status)
            client.upload(shop.mechanic, job.id, VideoKind.FINAL)
            assertEquals(JobStage.COMPLETED, client.action(shop.mechanic, job.id, "complete").body<JobDto>().stage)
            val car = client.get("/customer/vehicles") { bearerAuth(anu) }.body<List<MyVehicleDto>>().single()
            assertEquals(VehicleStatus.READY, car.status)
            val done = client.get("/public/jobs/$token").body<CustomerJobView>()
            assertEquals(listOf(VideoKind.INTRO, VideoKind.INSPECTION, VideoKind.FINAL), done.videos.map { it.kind })

            // A new visit gets a new job.
            val next = client.assign(shop)
            assertTrue(next.id != job.id)
        }
    }

    @Test
    fun onlyTheAssignedMechanicWorksTheJobAndOnlyDeskRolesAssign() {
        authTest { client ->
            val shop = client.shop()
            val other = client.shop("owner@b.test", "Other Garage", "9000000001", "other@mail.test")
            // A mechanic from another workshop can't be assigned, and mechanics can't assign.
            assertEquals(HttpStatusCode.BadRequest, client.postJson("/jobs", AssignJobRequest(shop.vehicle.id, other.mechanicId), shop.desk).status)
            assertEquals(HttpStatusCode.Forbidden, client.postJson("/jobs", AssignJobRequest(shop.vehicle.id, shop.mechanicId), shop.mechanic).status)
            assertEquals(HttpStatusCode.NotFound, client.postJson("/jobs", AssignJobRequest(other.vehicle.id, other.mechanicId), shop.desk).status)

            // Front desk can't list the team, but can see who to assign.
            val mechanics = client.get("/jobs/mechanics") { bearerAuth(shop.desk) }.body<List<MechanicOption>>()
            assertEquals(listOf(shop.mechanicId), mechanics.map { it.id })
            assertEquals(HttpStatusCode.Forbidden, client.get("/jobs/mechanics") { bearerAuth(shop.mechanic) }.status)

            val job = client.assign(shop)
            assertEquals(HttpStatusCode.NotFound, client.get("/mechanic/jobs/${job.id}") { bearerAuth(other.mechanic) }.status)
            assertEquals(HttpStatusCode.NotFound, client.upload(other.mechanic, job.id, VideoKind.INTRO).status)
            assertEquals(HttpStatusCode.Forbidden, client.get("/mechanic/jobs") { bearerAuth(shop.desk) }.status)

            // Only videos, and not too big.
            assertEquals(HttpStatusCode.BadRequest, client.upload(shop.mechanic, job.id, VideoKind.INTRO, type = ContentType.Image.PNG).status)
            assertEquals(HttpStatusCode.PayloadTooLarge, client.upload(shop.mechanic, job.id, VideoKind.INTRO, ByteArray(2 * 1024 * 1024)).status)

            // Bad links and other customers see nothing.
            assertEquals(HttpStatusCode.NotFound, client.get("/public/jobs/not-a-real-link").status)
            assertEquals(1, client.get("/jobs") { bearerAuth(shop.owner) }.body<List<JobDto>>().size)
        }
    }

    @Test
    fun formatsRupeesTheIndianWay() {
        assertEquals("₹0", formatRupees(0))
        assertEquals("₹500", formatRupees(50_000))
        assertEquals("₹1,250.50", formatRupees(125_050))
        assertEquals("₹12,34,567.05", formatRupees(123_456_705))
    }

    private companion object {
        val VIDEO = ByteArray(4096) { (it % 251).toByte() }
        val MP4 = ContentType("video", "mp4")
    }
}
