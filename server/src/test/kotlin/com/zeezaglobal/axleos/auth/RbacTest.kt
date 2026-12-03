package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.adminToken
import com.zeezaglobal.axleos.api.BranchDto
import com.zeezaglobal.axleos.api.CreateBranchRequest
import com.zeezaglobal.axleos.api.ResetPasswordRequest
import com.zeezaglobal.axleos.api.UpdateBranchRequest
import com.zeezaglobal.axleos.api.UpdateUserRequest
import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.authTest
import com.zeezaglobal.axleos.createBranch
import com.zeezaglobal.axleos.createUser
import com.zeezaglobal.axleos.createUserRaw
import com.zeezaglobal.axleos.login
import com.zeezaglobal.axleos.loginRaw
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.patch
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Two branches, A and B, with a full set of staff in A:
 * owner -> manager -> staff, mechanic, front desk.
 */
class RbacTest {

    private class World(
        val admin: String,
        val branchA: BranchDto,
        val branchB: BranchDto,
        val owner: String,
        val manager: String,
        val mechanic: String,
        val mechanicId: String,
        val frontDesk: String,
        val staff: String,
        val ownerB: String,
        val mechanicBId: String,
    )

    private suspend fun HttpClient.world(): World {
        val admin = adminToken()
        val a = createBranch(admin, "Branch A")
        val b = createBranch(admin, "Branch B")
        createUser(admin, "owner@a.test", Role.BRANCH_OWNER, listOf(a.id))
        createUser(admin, "owner@b.test", Role.BRANCH_OWNER, listOf(b.id))
        val owner = login("owner@a.test").accessToken
        val ownerB = login("owner@b.test").accessToken
        createUser(owner, "manager@a.test", Role.BRANCH_MANAGER, listOf(a.id))
        val manager = login("manager@a.test").accessToken
        val mechanicId = createUser(manager, "mechanic@a.test", Role.MECHANIC, listOf(a.id)).id
        createUser(manager, "desk@a.test", Role.FRONT_DESK, listOf(a.id))
        createUser(manager, "staff@a.test", Role.STAFF, listOf(a.id))
        val mechanicBId = createUser(ownerB, "mechanic@b.test", Role.MECHANIC, listOf(b.id)).id
        return World(
            admin = admin, branchA = a, branchB = b, owner = owner, manager = manager,
            mechanic = login("mechanic@a.test").accessToken, mechanicId = mechanicId,
            frontDesk = login("desk@a.test").accessToken, staff = login("staff@a.test").accessToken,
            ownerB = ownerB, mechanicBId = mechanicBId,
        )
    }

    private suspend fun HttpClient.patchUser(token: String, id: String, body: UpdateUserRequest): HttpResponse =
        patch("/users/$id") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body)
        }

    private suspend fun HttpClient.listUsers(token: String): HttpResponse = get("/users") { bearerAuth(token) }

    @Test
    fun managersCreateOnlyLowerRolesInTheirOwnBranch() = authTest { client ->
        val w = client.world()
        assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(w.manager, "m2@a.test", Role.BRANCH_MANAGER, listOf(w.branchA.id)).status)
        assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(w.manager, "o2@a.test", Role.BRANCH_OWNER, listOf(w.branchA.id)).status)
        assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(w.manager, "sa@a.test", Role.SUPER_ADMIN, emptyList()).status)
        assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(w.manager, "mech@b.test", Role.MECHANIC, listOf(w.branchB.id)).status)
    }

    @Test
    fun ownersCreateManagersButNotOwnersOrOtherBranches() = authTest { client ->
        val w = client.world()
        assertEquals(HttpStatusCode.Created, client.createUserRaw(w.owner, "m2@a.test", Role.BRANCH_MANAGER, listOf(w.branchA.id)).status)
        assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(w.owner, "o2@a.test", Role.BRANCH_OWNER, listOf(w.branchA.id)).status)
        assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(w.owner, "m@b.test", Role.BRANCH_MANAGER, listOf(w.branchB.id)).status)
    }

    @Test
    fun frontLineRolesCanNotManageUsers() = authTest { client ->
        val w = client.world()
        for (token in listOf(w.mechanic, w.frontDesk, w.staff)) {
            assertEquals(HttpStatusCode.Forbidden, client.listUsers(token).status)
            assertEquals(HttpStatusCode.Forbidden, client.createUserRaw(token, "x@a.test", Role.STAFF, listOf(w.branchA.id)).status)
            // But they can see themselves and their branch.
            assertEquals(HttpStatusCode.OK, client.get("/auth/me") { bearerAuth(token) }.status)
            assertEquals(listOf(w.branchA), client.get("/branches") { bearerAuth(token) }.body<List<BranchDto>>())
        }
    }

    @Test
    fun usersOnlySeePeopleInTheirOwnBranches() = authTest { client ->
        val w = client.world()
        val ownerSees = client.listUsers(w.owner).body<List<UserDto>>().map { it.email }.toSet()
        assertEquals(setOf("owner@a.test", "manager@a.test", "mechanic@a.test", "desk@a.test", "staff@a.test"), ownerSees)

        val adminSees = client.listUsers(w.admin).body<List<UserDto>>().size
        assertEquals(8, adminSees)

        // A user in another branch looks like it doesn't exist.
        assertEquals(HttpStatusCode.NotFound, client.get("/users/${w.mechanicBId}") { bearerAuth(w.owner) }.status)
        assertEquals(HttpStatusCode.NotFound, client.get("/users?branchId=${w.branchB.id}") { bearerAuth(w.manager) }.status)
    }

    @Test
    fun onlySuperAdminCreatesBranchesAndOwnersEditTheirOwn() = authTest { client ->
        val w = client.world()
        val create = client.post("/branches") {
            bearerAuth(w.owner)
            contentType(ContentType.Application.Json)
            setBody(CreateBranchRequest("Branch C"))
        }
        assertEquals(HttpStatusCode.Forbidden, create.status)

        suspend fun rename(token: String, branch: BranchDto) = client.patch("/branches/${branch.id}") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(UpdateBranchRequest(name = "Renamed"))
        }.status

        assertEquals(HttpStatusCode.OK, rename(w.owner, w.branchA))
        assertEquals(HttpStatusCode.NotFound, rename(w.owner, w.branchB))
        assertEquals(HttpStatusCode.Forbidden, rename(w.manager, w.branchA))
        assertEquals(HttpStatusCode.NotFound, client.get("/branches/${w.branchB.id}") { bearerAuth(w.manager) }.status)
        assertEquals(2, client.get("/branches") { bearerAuth(w.admin) }.body<List<BranchDto>>().size)
    }

    @Test
    fun deactivationTakesEffectImmediately() = authTest { client ->
        val w = client.world()
        assertEquals(HttpStatusCode.OK, client.patchUser(w.manager, w.mechanicId, UpdateUserRequest(active = false)).status)
        // The mechanic's existing access token stops working, and they can't log in again.
        assertEquals(HttpStatusCode.Unauthorized, client.get("/auth/me") { bearerAuth(w.mechanic) }.status)
        assertEquals(HttpStatusCode.Unauthorized, client.loginRaw("mechanic@a.test", com.zeezaglobal.axleos.PASSWORD).status)
    }

    @Test
    fun managersCanNotPromoteBeyondTheirOwnLevel() = authTest { client ->
        val w = client.world()
        assertEquals(HttpStatusCode.Forbidden, client.patchUser(w.manager, w.mechanicId, UpdateUserRequest(role = Role.BRANCH_MANAGER)).status)
        assertEquals(HttpStatusCode.Forbidden, client.patchUser(w.manager, w.mechanicId, UpdateUserRequest(branchIds = listOf(w.branchB.id))).status)
        val changed = client.patchUser(w.manager, w.mechanicId, UpdateUserRequest(role = Role.FRONT_DESK))
        assertEquals(HttpStatusCode.OK, changed.status)
        assertEquals(Role.FRONT_DESK, changed.body<UserDto>().role)
    }

    @Test
    fun nobodyChangesTheirOwnRoleOrStatus() = authTest { client ->
        val w = client.world()
        val adminId = client.get("/auth/me") { bearerAuth(w.admin) }.body<UserDto>().id
        assertEquals(HttpStatusCode.Forbidden, client.patchUser(w.admin, adminId, UpdateUserRequest(active = false)).status)
        val managerId = client.get("/auth/me") { bearerAuth(w.manager) }.body<UserDto>().id
        assertEquals(HttpStatusCode.Forbidden, client.patchUser(w.manager, managerId, UpdateUserRequest(role = Role.BRANCH_OWNER)).status)
    }

    @Test
    fun managersResetPasswordsForTheirStaff() = authTest { client ->
        val w = client.world()
        val reset = client.post("/users/${w.mechanicId}/reset-password") {
            bearerAuth(w.manager)
            contentType(ContentType.Application.Json)
            setBody(ResetPasswordRequest("brand-new-pass-1"))
        }
        assertEquals(HttpStatusCode.NoContent, reset.status)
        client.login("mechanic@a.test", "brand-new-pass-1")

        val other = client.post("/users/${w.mechanicBId}/reset-password") {
            bearerAuth(w.manager)
            contentType(ContentType.Application.Json)
            setBody(ResetPasswordRequest("brand-new-pass-1"))
        }
        assertEquals(HttpStatusCode.NotFound, other.status)
    }

    @Test
    fun branchRulesAndDuplicatesAreValidated() = authTest { client ->
        val w = client.world()
        assertEquals(HttpStatusCode.BadRequest, client.createUserRaw(w.admin, "x@a.test", Role.MECHANIC, emptyList()).status)
        assertEquals(HttpStatusCode.BadRequest, client.createUserRaw(w.admin, "x@a.test", Role.MECHANIC, listOf(w.branchA.id, w.branchB.id)).status)
        assertEquals(HttpStatusCode.BadRequest, client.createUserRaw(w.admin, "x@a.test", Role.SUPER_ADMIN, listOf(w.branchA.id)).status)
        assertEquals(HttpStatusCode.BadRequest, client.createUserRaw(w.admin, "x@a.test", Role.MECHANIC, listOf("no-such-branch")).status)
        assertEquals(HttpStatusCode.Conflict, client.createUserRaw(w.admin, "MECHANIC@a.test", Role.MECHANIC, listOf(w.branchA.id)).status)
        // Owners can own several branches.
        assertEquals(HttpStatusCode.Created, client.createUserRaw(w.admin, "multi@x.test", Role.BRANCH_OWNER, listOf(w.branchA.id, w.branchB.id)).status)
    }
}
