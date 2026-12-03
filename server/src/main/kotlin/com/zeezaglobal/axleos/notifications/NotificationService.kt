package com.zeezaglobal.axleos.notifications

import com.zeezaglobal.axleos.api.AnnouncementResult
import com.zeezaglobal.axleos.api.CustomerNotificationDto
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.RegisterDeviceRequest
import com.zeezaglobal.axleos.api.SendAnnouncementRequest
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.db.CustomerNotifications
import com.zeezaglobal.axleos.db.DeviceTokens
import com.zeezaglobal.axleos.db.StaffDeviceTokens
import com.zeezaglobal.axleos.plugins.BadRequest
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * Customer notifications: every message is saved to the customer's in-app inbox, then pushed
 * to each phone where they're signed in to the app. Customers are identified by phone number.
 */
class NotificationService(
    private val db: AppDatabase,
    private val push: PushSender,
    private val customers: CustomerRepository,
    private val branches: BranchRepository,
) {
    private val log = LoggerFactory.getLogger(NotificationService::class.java)

    // ---- Devices (customer app) ----

    /** Links this app install to the customer. A token moves to whoever signed in on it last. */
    suspend fun registerDevice(phone: String, request: RegisterDeviceRequest) {
        val token = request.token.trim()
        if (token.isEmpty() || token.length > 512) throw BadRequest("Invalid device token")
        db.query {
            DeviceTokens.deleteWhere { DeviceTokens.token eq token }
            DeviceTokens.insert {
                it[DeviceTokens.token] = token
                it[DeviceTokens.phone] = phone
                it[DeviceTokens.platform] = request.platform.name
                it[DeviceTokens.updatedAt] = System.currentTimeMillis()
            }
        }
    }

    /** On sign-out, so the phone stops getting this customer's notifications. */
    suspend fun unregisterDevice(phone: String, token: String) = db.query {
        DeviceTokens.deleteWhere { (DeviceTokens.token eq token.trim()) and (DeviceTokens.phone eq phone) }
    }

    /** Links a staff app install (the mechanic app) to the signed-in user. */
    suspend fun registerStaffDevice(userId: String, token: String) {
        val clean = token.trim()
        if (clean.isEmpty() || clean.length > 512) throw BadRequest("Invalid device token")
        db.query {
            StaffDeviceTokens.deleteWhere { StaffDeviceTokens.token eq clean }
            StaffDeviceTokens.insert {
                it[StaffDeviceTokens.token] = clean
                it[StaffDeviceTokens.userId] = userId
                it[StaffDeviceTokens.updatedAt] = System.currentTimeMillis()
            }
        }
    }

    suspend fun unregisterStaffDevice(userId: String, token: String) = db.query {
        StaffDeviceTokens.deleteWhere { (StaffDeviceTokens.token eq token.trim()) and (StaffDeviceTokens.userId eq userId) }
    }

    /** Pushes to a staff member's phones (no inbox: their app shows the job itself). Best effort. */
    suspend fun notifyStaff(userId: String, title: String, body: String, data: Map<String, String> = emptyMap()) {
        val tokens = db.query { StaffDeviceTokens.selectAll().where { StaffDeviceTokens.userId eq userId }.map { it[StaffDeviceTokens.token] } }
        if (tokens.isEmpty()) return
        val stale = try {
            push.send(tokens, PushMessage(title, body, PushChannels.JOBS, data))
        } catch (e: Exception) {
            log.warn("Push to staff failed", e)
            return
        }
        if (stale.isNotEmpty()) db.query { StaffDeviceTokens.deleteWhere { StaffDeviceTokens.token inList stale } }
    }

    // ---- Inbox (customer app) ----

    suspend fun inbox(phone: String): List<CustomerNotificationDto> = db.query {
        CustomerNotifications.selectAll()
            .where { CustomerNotifications.phone eq phone }
            .orderBy(CustomerNotifications.createdAt, SortOrder.DESC)
            .limit(INBOX_SIZE)
            .map {
                CustomerNotificationDto(
                    id = it[CustomerNotifications.id],
                    kind = NotificationKind.valueOf(it[CustomerNotifications.kind]),
                    title = it[CustomerNotifications.title],
                    body = it[CustomerNotifications.body],
                    vehicleId = it[CustomerNotifications.vehicleId],
                    createdAt = it[CustomerNotifications.createdAt],
                    read = it[CustomerNotifications.readAt] != null,
                )
            }
    }

    suspend fun markAllRead(phone: String) = db.query {
        CustomerNotifications.update({ (CustomerNotifications.phone eq phone) and CustomerNotifications.readAt.isNull() }) {
            it[CustomerNotifications.readAt] = System.currentTimeMillis()
        }
    }

    // ---- Sending (staff) ----

    /** Messages every customer of one branch, or of all the sender's branches. */
    suspend fun announce(actor: UserPrincipal, request: SendAnnouncementRequest): AnnouncementResult {
        actor.require(Permission.NOTIFICATION_SEND)
        request.branchId?.let(actor::requireBranchAccess)
        val title = request.title.trim()
        val body = request.body.trim()
        if (title.isEmpty() || title.length > 80) throw BadRequest("Title must be 1 to 80 characters")
        if (body.isEmpty() || body.length > 500) throw BadRequest("Message must be 1 to 500 characters")

        val (phones, workshop) = db.query {
            val list = when {
                request.branchId != null -> customers.listInBranches(setOf(request.branchId!!))
                actor.role.isGlobal -> customers.listAll()
                else -> customers.listInBranches(actor.branchIds)
            }
            // Sign announcements with the workshop's name when they come from one branch.
            val branchIds = list.map { it.branchId }.toSet()
            val name = branchIds.singleOrNull()?.let { branches.findById(it)?.name }
            list.map { it.phone }.distinct() to name
        }
        val devices = notify(
            phones,
            NotificationKind.ANNOUNCEMENT,
            title = workshop?.let { "$it: $title" }?.take(120) ?: title,
            body = body,
            vehicleId = null,
        )
        return AnnouncementResult(customers = phones.size, devices = devices)
    }

    /**
     * Saves the message to each customer's inbox, then pushes it to their devices.
     * A failed push is logged, not thrown: the message is still in the inbox.
     * Returns how many devices it was pushed to.
     */
    suspend fun notify(
        phones: Collection<String>,
        kind: NotificationKind,
        title: String,
        body: String,
        vehicleId: String?,
        extra: Map<String, String> = emptyMap(),
    ): Int {
        if (phones.isEmpty()) return 0
        val now = System.currentTimeMillis()
        val tokens = db.query {
            CustomerNotifications.batchInsert(phones) { phone ->
                this[CustomerNotifications.id] = UUID.randomUUID().toString()
                this[CustomerNotifications.phone] = phone
                this[CustomerNotifications.kind] = kind.name
                this[CustomerNotifications.title] = title
                this[CustomerNotifications.body] = body
                this[CustomerNotifications.vehicleId] = vehicleId
                this[CustomerNotifications.createdAt] = now
            }
            DeviceTokens.selectAll().where { DeviceTokens.phone inList phones }.map { it[DeviceTokens.token] }
        }
        if (tokens.isEmpty()) return 0

        val channel = if (kind == NotificationKind.ANNOUNCEMENT) PushChannels.ANNOUNCEMENTS else PushChannels.VEHICLE_STATUS
        val data = buildMap {
            putAll(extra)
            put("kind", kind.name)
            vehicleId?.let { put("vehicleId", it) }
        }
        val stale = try {
            push.send(tokens, PushMessage(title, body, channel, data))
        } catch (e: Exception) {
            log.warn("Push failed; the message is still in the customers' inbox", e)
            return 0
        }
        if (stale.isNotEmpty()) db.query { DeviceTokens.deleteWhere { DeviceTokens.token inList stale } }
        return tokens.size - stale.size
    }

    private companion object {
        const val INBOX_SIZE = 100
    }
}
