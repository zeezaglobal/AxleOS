package com.zeezaglobal.axleos.users

import com.zeezaglobal.axleos.api.CreateUserRequest
import com.zeezaglobal.axleos.api.ResetPasswordRequest
import com.zeezaglobal.axleos.api.UpdateUserRequest
import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.auth.PasswordHasher
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.RefreshTokenRepository
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.canManage
import com.zeezaglobal.axleos.auth.canView
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.Forbidden
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Validation

class UserService(
    private val db: AppDatabase,
    private val users: UserRepository,
    private val branches: BranchRepository,
    private val refreshTokens: RefreshTokenRepository,
    private val hasher: PasswordHasher,
) {
    /** Super admins see everyone; others see users in their own branches. */
    suspend fun list(actor: UserPrincipal, branchId: String?): List<UserDto> {
        actor.require(Permission.USER_READ)
        branchId?.let(actor::requireBranchAccess)
        return db.query {
            when {
                branchId != null -> users.listInBranches(setOf(branchId))
                actor.role.isGlobal -> users.listAll()
                else -> users.listInBranches(actor.branchIds)
            }
        }.map { it.toDto() }
    }

    suspend fun get(actor: UserPrincipal, id: String): UserDto = db.query { findVisible(actor, id) }.toDto()

    suspend fun create(actor: UserPrincipal, request: CreateUserRequest): UserDto {
        actor.require(Permission.USER_CREATE)
        val email = UserRepository.normalizeEmail(request.email)
        val name = request.name.trim()
        val branchIds = request.branchIds.toSet()

        Validation.email(email)
        Validation.personName(name)
        PasswordHasher.validate(request.password)
        validateBranchCount(request.role, branchIds)
        if (!actor.canManage(request.role, branchIds)) throw Forbidden(cannotManage(request.role))

        val passwordHash = hasher.hash(request.password)
        return db.query {
            requireBranchesExist(branchIds)
            if (users.findByEmail(email) != null) throw Conflict("A user with this email already exists")
            users.create(email, passwordHash, name, request.role, branchIds)
        }.toDto()
    }

    suspend fun update(actor: UserPrincipal, id: String, request: UpdateUserRequest): UserDto = db.query {
        actor.require(Permission.USER_UPDATE)
        val target = findVisible(actor, id)

        val newName = request.name?.trim() ?: target.name
        val newRole = request.role ?: target.role
        val newBranchIds = request.branchIds?.toSet() ?: target.branchIds
        val newActive = request.active ?: target.active
        Validation.personName(newName)

        val changesAccess = newRole != target.role || newBranchIds != target.branchIds || newActive != target.active
        if (target.id == actor.id) {
            // Nobody can raise their own role, move themselves, or lock themselves out.
            if (changesAccess) throw Forbidden("You can't change your own role, branches or active status")
        } else {
            if (!actor.canManage(target.role, target.branchIds)) throw Forbidden(cannotManage(target.role))
            if (!actor.canManage(newRole, newBranchIds)) throw Forbidden(cannotManage(newRole))
            validateBranchCount(newRole, newBranchIds)
            requireBranchesExist(newBranchIds)
        }

        users.update(target.id, newName, newRole, newActive, newBranchIds)
        // Signed-in sessions end when access is reduced; new tokens will carry the new role.
        if (changesAccess) refreshTokens.revokeAllForUser(target.id)
        users.findById(target.id)!!.toDto()
    }

    /** For staff who forgot their password. Users change their own via /auth/change-password. */
    suspend fun resetPassword(actor: UserPrincipal, id: String, request: ResetPasswordRequest) {
        actor.require(Permission.USER_RESET_PASSWORD)
        PasswordHasher.validate(request.newPassword)
        val passwordHash = hasher.hash(request.newPassword)
        db.query {
            val target = findVisible(actor, id)
            if (target.id == actor.id) throw BadRequest("Use /auth/change-password to change your own password")
            if (!actor.canManage(target.role, target.branchIds)) throw Forbidden(cannotManage(target.role))
            users.setPasswordHash(target.id, passwordHash)
            refreshTokens.revokeAllForUser(target.id)
        }
    }

    /** Users outside the actor's view are reported as missing, so their ids aren't confirmed. */
    private fun findVisible(actor: UserPrincipal, id: String): UserRecord {
        val user = users.findById(id)
        if (user == null || !actor.canView(user)) throw NotFound("User not found")
        return user
    }

    private fun requireBranchesExist(branchIds: Set<String>) {
        val missing = branches.missing(branchIds)
        if (missing.isNotEmpty()) throw BadRequest("Unknown branch ids: ${missing.sorted().joinToString()}")
    }

    private fun validateBranchCount(role: Role, branchIds: Set<String>) {
        if (!role.allowedBranchCount(branchIds.size)) {
            throw BadRequest(
                when (role) {
                    Role.SUPER_ADMIN -> "A super admin can't belong to a branch"
                    Role.BRANCH_OWNER -> "A branch owner needs at least one branch"
                    else -> "A ${role.displayName.lowercase()} must belong to exactly one branch"
                },
            )
        }
    }

    private fun cannotManage(role: Role) = "You can't manage ${role.displayName} accounts in these branches"
}
