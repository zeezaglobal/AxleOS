package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.ADMIN_EMAIL
import com.zeezaglobal.axleos.PASSWORD
import com.zeezaglobal.axleos.api.BranchDto
import com.zeezaglobal.axleos.api.RegisterRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.createUserRaw
import com.zeezaglobal.axleos.login
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals

class RegisterTest {

    private suspend fun HttpClient.register(email: String, branch: String = "Axle Motors"): HttpResponse =
        post("/auth/register") {
            contentType(ContentType.Application.Json)
            setBody(RegisterRequest(name = "Ravi", email = email, password = PASSWORD, branchName = branch))
        }

    @Test
    fun signUpCreatesAnOwnerWithTheirOwnBranch() = authTest { client ->
        val response = client.register("ravi@shop.test")
        assertEquals(HttpStatusCode.Created, response.status)
        val tokens = response.body<TokenResponse>()
        assertEquals(Role.BRANCH_OWNER, tokens.user.role)
        assertEquals(1, tokens.user.branchIds.size)

        val branches = client.get("/branches") { bearerAuth(tokens.accessToken) }.body<List<BranchDto>>()
        assertEquals(listOf("Axle Motors"), branches.map { it.name })

        // The new owner can staff their branch and log in again later.
        val manager = client.createUserRaw(tokens.accessToken, "m@shop.test", Role.BRANCH_MANAGER, tokens.user.branchIds)
        assertEquals(HttpStatusCode.Created, manager.status)
        client.login("ravi@shop.test")
    }

    @Test
    fun signUpsAreKeptApart() = authTest { client ->
        val a = client.register("a@shop.test", "Shop A").body<TokenResponse>()
        client.register("b@shop.test", "Shop B")
        val seen = client.get("/branches") { bearerAuth(a.accessToken) }.body<List<BranchDto>>()
        assertEquals(listOf("Shop A"), seen.map { it.name })
    }

    @Test
    fun signUpRejectsTakenEmailsAndBadInput() = authTest { client ->
        assertEquals(HttpStatusCode.Conflict, client.register(ADMIN_EMAIL).status)
        assertEquals(HttpStatusCode.BadRequest, client.register("not-an-email").status)
        assertEquals(HttpStatusCode.BadRequest, client.register("x@shop.test", branch = " ").status)
    }
}
