package com.zeezaglobal.axleos.auth

import kotlinx.serialization.Serializable

/**
 * Who a user is in AxleOS. Shared by the server (which enforces it) and the
 * apps (which use it to show or hide features).
 *
 * Every role except [SUPER_ADMIN] is tied to branches:
 * - [SUPER_ADMIN] belongs to no branch and can act on all of them.
 * - [BRANCH_OWNER] owns one or more branches.
 * - Every other role belongs to exactly one branch.
 */
@Serializable
enum class Role(val displayName: String) {
    SUPER_ADMIN("Super Admin"),
    BRANCH_OWNER("Branch Owner"),
    BRANCH_MANAGER("Branch Manager"),
    STAFF("Staff"),
    MECHANIC("Mechanic"),
    FRONT_DESK("Front Desk");

    /** What this role is allowed to do. Branch scope is checked separately by the server. */
    val permissions: Set<Permission>
        get() = when (this) {
            SUPER_ADMIN -> Permission.entries.toSet()
            BRANCH_OWNER -> setOf(
                Permission.BRANCH_READ,
                Permission.BRANCH_UPDATE,
                Permission.USER_READ,
                Permission.USER_CREATE,
                Permission.USER_UPDATE,
                Permission.USER_RESET_PASSWORD,
                Permission.CUSTOMER_SET_PASSWORD,
                Permission.NOTIFICATION_SEND,
            ) + CUSTOMERS_AND_VEHICLES
            BRANCH_MANAGER -> setOf(
                Permission.BRANCH_READ,
                Permission.USER_READ,
                Permission.USER_CREATE,
                Permission.USER_UPDATE,
                Permission.USER_RESET_PASSWORD,
                Permission.CUSTOMER_SET_PASSWORD,
                Permission.NOTIFICATION_SEND,
            ) + CUSTOMERS_AND_VEHICLES
            // Front desk books customers and their vehicles in.
            FRONT_DESK -> setOf(Permission.BRANCH_READ) + CUSTOMERS_AND_VEHICLES
            // Mechanics work their assigned jobs and update vehicle status, but can't add records.
            MECHANIC -> setOf(
                Permission.BRANCH_READ,
                Permission.CUSTOMER_READ,
                Permission.VEHICLE_READ,
                Permission.VEHICLE_UPDATE_STATUS,
                Permission.JOB_WORK,
            )
            // Staff can look customers and vehicles up, but not change them.
            STAFF -> setOf(
                Permission.BRANCH_READ,
                Permission.CUSTOMER_READ,
                Permission.VEHICLE_READ,
            )
        }

    /** Roles this role may create, edit, deactivate or reset passwords for. */
    val manageableRoles: Set<Role>
        get() = when (this) {
            SUPER_ADMIN -> entries.toSet()
            BRANCH_OWNER -> setOf(BRANCH_MANAGER, STAFF, MECHANIC, FRONT_DESK)
            BRANCH_MANAGER -> setOf(STAFF, MECHANIC, FRONT_DESK)
            STAFF, MECHANIC, FRONT_DESK -> emptySet()
        }

    /** True if this role is not limited to particular branches. */
    val isGlobal: Boolean get() = this == SUPER_ADMIN

    fun has(permission: Permission): Boolean = permission in permissions

    fun canManage(role: Role): Boolean = role in manageableRoles

    /** How many branches a user with this role must belong to. */
    fun allowedBranchCount(count: Int): Boolean = when (this) {
        SUPER_ADMIN -> count == 0
        BRANCH_OWNER -> count >= 1
        else -> count == 1
    }
}

// Top level, not in a companion: @Serializable enums need their companion left to the plugin.
private val CUSTOMERS_AND_VEHICLES = setOf(
    Permission.CUSTOMER_READ,
    Permission.CUSTOMER_CREATE,
    Permission.VEHICLE_READ,
    Permission.VEHICLE_CREATE,
    Permission.VEHICLE_UPDATE_STATUS,
    Permission.JOB_ASSIGN,
)
