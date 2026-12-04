package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.plugins.Forbidden
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Unauthorized
import com.zeezaglobal.axleos.users.UserRecord
import io.ktor.server.application.ApplicationCall
import io.ktor.server.auth.principal

/**
 * The logged-in user for this request. Loaded fresh from the database on every request,
 * so role changes and deactivation take effect immediately, not when the token expires.
 */
data class UserPrincipal(
    val id: String,
    val email: String,
    val role: Role,
    val branchIds: Set<String>,
)

fun ApplicationCall.currentUser(): UserPrincipal = principal<UserPrincipal>() ?: throw Unauthorized()

/*
 * Authorization has two layers:
 * 1. Permission: does the role allow this kind of action at all? (Role.permissions)
 * 2. Scope: is the target inside the user's branches, and below them in the hierarchy?
 *    Super admins are global; everyone else only reaches their own branches.
 */

fun UserPrincipal.require(permission: Permission) {
    if (!role.has(permission)) throw Forbidden()
}

fun UserPrincipal.canAccessBranch(branchId: String): Boolean = role.isGlobal || branchId in branchIds

/** Branches outside the user's scope look missing, so their ids aren't confirmed to exist. */
fun UserPrincipal.requireBranchAccess(branchId: String) {
    if (!canAccessBranch(branchId)) throw NotFound("Branch not found")
}

/**
 * Can this user manage someone with [targetRole] in [targetBranchIds]?
 * The role must be below theirs, and every target branch must be one of theirs.
 */
fun UserPrincipal.canManage(targetRole: Role, targetBranchIds: Set<String>): Boolean {
    if (!role.canManage(targetRole)) return false
    if (role.isGlobal) return true
    return targetBranchIds.isNotEmpty() && branchIds.containsAll(targetBranchIds)
}

/** Users can always see themselves, plus anyone sharing a branch if they have USER_READ. */
fun UserPrincipal.canView(user: UserRecord): Boolean {
    if (user.id == id) return true
    if (!role.has(Permission.USER_READ)) return false
    return role.isGlobal || user.branchIds.any { it in branchIds }
}

/**
 * A signed-in customer-app user. [key] is what they proved they own: a phone number in
 * international format ("+919847012345") or a lowercase email. They only reach customer records
 * with that phone number or email.
 */
data class CustomerPrincipal(val key: String) {
    val email: String? get() = key.takeIf { '@' in it }
    val phone: String? get() = key.takeIf { '@' !in it }
}

fun ApplicationCall.currentCustomer(): CustomerPrincipal = principal<CustomerPrincipal>() ?: throw Unauthorized()
