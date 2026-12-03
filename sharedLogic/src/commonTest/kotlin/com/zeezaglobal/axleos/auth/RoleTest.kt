package com.zeezaglobal.axleos.auth

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RoleTest {

    @Test
    fun superAdminHasEveryPermissionAndManagesEveryRole() {
        assertEquals(Permission.entries.toSet(), Role.SUPER_ADMIN.permissions)
        assertEquals(Role.entries.toSet(), Role.SUPER_ADMIN.manageableRoles)
    }

    @Test
    fun rolesOnlyManageRolesBelowThem() {
        assertFalse(Role.BRANCH_OWNER.canManage(Role.BRANCH_OWNER))
        assertFalse(Role.BRANCH_OWNER.canManage(Role.SUPER_ADMIN))
        assertTrue(Role.BRANCH_OWNER.canManage(Role.BRANCH_MANAGER))
        assertFalse(Role.BRANCH_MANAGER.canManage(Role.BRANCH_MANAGER))
        assertTrue(Role.BRANCH_MANAGER.canManage(Role.MECHANIC))
        for (role in listOf(Role.STAFF, Role.MECHANIC, Role.FRONT_DESK)) {
            assertTrue(role.manageableRoles.isEmpty(), "$role should manage nobody")
        }
    }

    @Test
    fun anyRoleThatManagesUsersCanReadAndCreateThem() {
        for (role in Role.entries.filter { it.manageableRoles.isNotEmpty() }) {
            assertTrue(role.has(Permission.USER_READ), "$role")
            assertTrue(role.has(Permission.USER_CREATE), "$role")
        }
    }

    @Test
    fun branchCountRules() {
        assertTrue(Role.SUPER_ADMIN.allowedBranchCount(0))
        assertFalse(Role.SUPER_ADMIN.allowedBranchCount(1))
        assertFalse(Role.BRANCH_OWNER.allowedBranchCount(0))
        assertTrue(Role.BRANCH_OWNER.allowedBranchCount(3))
        assertTrue(Role.MECHANIC.allowedBranchCount(1))
        assertFalse(Role.MECHANIC.allowedBranchCount(2))
    }
}
