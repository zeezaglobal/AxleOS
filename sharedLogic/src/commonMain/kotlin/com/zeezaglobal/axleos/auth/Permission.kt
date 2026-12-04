package com.zeezaglobal.axleos.auth

import kotlinx.serialization.Serializable

/**
 * Individual actions the server checks. Roles map to sets of these in [Role.permissions].
 * Add new permissions here as features (job cards, invoices, ...) are built, then grant
 * them to roles in [Role.permissions].
 */
@Serializable
enum class Permission {
    BRANCH_CREATE,
    BRANCH_READ,
    BRANCH_UPDATE,
    USER_READ,
    USER_CREATE,
    USER_UPDATE,
    USER_RESET_PASSWORD,
    CUSTOMER_READ,
    CUSTOMER_CREATE,
    /** Set the password a customer signs in to the app with (by their email). */
    CUSTOMER_SET_PASSWORD,
    VEHICLE_READ,
    VEHICLE_CREATE,
    /** Move a vehicle through its visit (checked in, in service, ready...). Notifies the customer. */
    VEHICLE_UPDATE_STATUS,
    /** Send announcements to a branch's customers. */
    NOTIFICATION_SEND,
    /** Assign a mechanic to a vehicle (opens a service job). */
    JOB_ASSIGN,
    /** Work the jobs assigned to you: videos, quotes, finishing. */
    JOB_WORK,
}
