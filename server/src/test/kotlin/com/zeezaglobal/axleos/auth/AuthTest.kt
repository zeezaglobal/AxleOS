package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.ADMIN_EMAIL
import com.zeezaglobal.axleos.ADMIN_PASSWORD
import com.zeezaglobal.axleos.api.ChangePasswordRequest
import com.zeezaglobal.axleos.api.LogoutRequest
import com.zeezaglobal.axleos.api.RefreshRequest
import com.zeezaglobal.axleos.api.TokenResponse
import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.login
import com.zeezaglobal.axleos.loginRaw
import com.zeezaglobal.axleos.testConfig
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
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class AuthTest {

    private suspend fun HttpClient.refresh(token: String): HttpResponse = post("/auth/refresh") {
        contentType(ContentType.Application.Json)
        setBody(RefreshRequest(token))
    }

    @Test
    fun loginReturnsTokensRoleAndPermissions() = authTest { client ->
        val tokens = client.login(ADMIN_EMAIL, ADMIN_PASSWORD)
        assertTrue(tokens.accessToken.isNotBlank())
        assertTrue(tokens.refreshToken.isNotBlank())
        assertEquals(15 * 60L, tokens.expiresIn)
        assertEquals(Role.SUPER_ADMIN, tokens.user.role)
        assertEquals(Permission.entries.toSet(), tokens.user.permissions)
    }

    @Test
    fun emailIsCaseInsensitive() = authTest { client ->
        client.login(ADMIN_EMAIL.uppercase(), ADMIN_PASSWORD)
    }

    @Test
    fun wrongPasswordAndUnknownEmailGetTheSameAnswer() = authTest { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.loginRaw(ADMIN_EMAIL, "wrong-password").status)
        assertEquals(HttpStatusCode.Unauthorized, client.loginRaw("nobody@test.local", "wrong-password").status)
    }

    @Test
    fun meNeedsAValidToken() = authTest { client ->
        assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me").status)
        assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me") { bearerAuth("not-a-jwt") }.status)

        val token = client.login(ADMIN_EMAIL, ADMIN_PASSWORD).accessToken
        val me = client.get("/auth/me") { bearerAuth(token) }
        assertEquals(HttpStatusCode.OK, me.status)
        assertEquals(ADMIN_EMAIL, me.body<UserDto>().email)
    }

    @Test
    fun refreshTokensWorkOnceAndReuseEndsAllSessions() = authTest { client ->
        val first = client.login(ADMIN_EMAIL, ADMIN_PASSWORD)

        val second = client.refresh(first.refreshToken)
        assertEquals(HttpStatusCode.OK, second.status)
        val secondTokens = second.body<TokenResponse>()
        assertNotEquals(first.refreshToken, secondTokens.refreshToken)

        // Replaying the used token is treated as theft...
        assertEquals(HttpStatusCode.Unauthorized, client.refresh(first.refreshToken).status)
        // ...which also kills the token that was issued in its place.
        assertEquals(HttpStatusCode.Unauthorized, client.refresh(secondTokens.refreshToken).status)
    }

    @Test
    fun logoutEndsTheRefreshToken() = authTest { client ->
        val tokens = client.login(ADMIN_EMAIL, ADMIN_PASSWORD)
        val logout = client.post("/auth/logout") {
            contentType(ContentType.Application.Json)
            setBody(LogoutRequest(tokens.refreshToken))
        }
        assertEquals(HttpStatusCode.NoContent, logout.status)
        assertEquals(HttpStatusCode.Unauthorized, client.refresh(tokens.refreshToken).status)
    }

    @Test
    fun changePasswordEndsOtherSessions() = authTest { client ->
        val other = client.login(ADMIN_EMAIL, ADMIN_PASSWORD)
        val current = client.login(ADMIN_EMAIL, ADMIN_PASSWORD)

        val wrong = client.post("/auth/change-password") {
            bearerAuth(current.accessToken)
            contentType(ContentType.Application.Json)
            setBody(ChangePasswordRequest("not-it", "new-password-456"))
        }
        assertEquals(HttpStatusCode.BadRequest, wrong.status)

        val changed = client.post("/auth/change-password") {
            bearerAuth(current.accessToken)
            contentType(ContentType.Application.Json)
            setBody(ChangePasswordRequest(ADMIN_PASSWORD, "new-password-456"))
        }
        assertEquals(HttpStatusCode.OK, changed.status)

        assertEquals(HttpStatusCode.Unauthorized, client.refresh(other.refreshToken).status)
        assertEquals(HttpStatusCode.Unauthorized, client.loginRaw(ADMIN_EMAIL, ADMIN_PASSWORD).status)
        client.login(ADMIN_EMAIL, "new-password-456")
    }

    @Test
    fun loginIsRateLimited() = authTest(testConfig(loginAttemptsPerMinute = 3)) { client ->
        repeat(3) { assertEquals(HttpStatusCode.Unauthorized, client.loginRaw(ADMIN_EMAIL, "wrong-password").status) }
        assertEquals(HttpStatusCode.TooManyRequests, client.loginRaw(ADMIN_EMAIL, ADMIN_PASSWORD).status)
    }
}
