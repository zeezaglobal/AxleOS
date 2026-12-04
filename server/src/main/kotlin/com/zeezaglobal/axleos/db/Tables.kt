package com.zeezaglobal.axleos.db

import org.jetbrains.exposed.v1.core.ReferenceOption
import org.jetbrains.exposed.v1.core.Table

// IDs are UUID strings. Timestamps are epoch milliseconds.

object Users : Table("users") {
    val id = varchar("id", 36)
    val email = varchar("email", 254).uniqueIndex()
    val passwordHash = varchar("password_hash", 100)
    val name = varchar("name", 120)
    val role = varchar("role", 32)
    val active = bool("active").default(true)
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)
}

object Branches : Table("branches") {
    val id = varchar("id", 36)
    val name = varchar("name", 120)
    val address = varchar("address", 500).default("")
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)
}

/** Which branches a user belongs to (owners can have several, most roles have one). */
object UserBranches : Table("user_branches") {
    val userId = varchar("user_id", 36).references(Users.id, onDelete = ReferenceOption.CASCADE)
    val branchId = varchar("branch_id", 36).references(Branches.id, onDelete = ReferenceOption.CASCADE)

    override val primaryKey = PrimaryKey(userId, branchId)
}

/** Refresh tokens are stored only as SHA-256 hashes, so a database leak doesn't expose them. */
object RefreshTokens : Table("refresh_tokens") {
    val id = varchar("id", 36)
    val userId = varchar("user_id", 36).references(Users.id, onDelete = ReferenceOption.CASCADE).index()
    val tokenHash = varchar("token_hash", 64).uniqueIndex()
    val expiresAt = long("expires_at")
    val revoked = bool("revoked").default(false)

    override val primaryKey = PrimaryKey(id)
}

/** Customers belong to one branch. A phone number is unique within a branch. */
object Customers : Table("customers") {
    val id = varchar("id", 36)
    val branchId = varchar("branch_id", 36).references(Branches.id, onDelete = ReferenceOption.CASCADE).index()
    val name = varchar("name", 120)
    val phone = varchar("phone", 20)
    val email = varchar("email", 254).default("")
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex(branchId, phone)
    }
}

/** Vehicles belong to a customer and carry the customer's branch. A plate is unique within a branch. */
object Vehicles : Table("vehicles") {
    val id = varchar("id", 36)
    val branchId = varchar("branch_id", 36).references(Branches.id, onDelete = ReferenceOption.CASCADE).index()
    val customerId = varchar("customer_id", 36).references(Customers.id, onDelete = ReferenceOption.CASCADE).index()
    val registrationNumber = varchar("registration_number", 15)
    val make = varchar("make", 60)
    val model = varchar("model", 60)
    val year = integer("year").nullable()
    val color = varchar("color", 30).default("")
    val createdAt = long("created_at")
    /** A [com.zeezaglobal.axleos.api.VehicleStatus] name. */
    val status = varchar("status", 24).default("CHECKED_IN")
    val statusNote = varchar("status_note", 300).default("")
    val statusUpdatedAt = long("status_updated_at").default(0)

    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex(branchId, registrationNumber)
    }
}

/**
 * Customer app accounts. The email is the customer's identity: they see every vehicle a workshop
 * recorded under it, so it must be verified (by an emailed code, or by Google) before use.
 */
object CustomerAccounts : Table("customer_accounts") {
    val id = varchar("id", 36)
    /** Lowercase. */
    val email = varchar("email", 254).uniqueIndex()
    val name = varchar("name", 120)
    /** Null for accounts that only sign in with Google. */
    val passwordHash = varchar("password_hash", 60).nullable()
    /** Google's stable user id ("sub"), once they've signed in with Google. */
    val googleSubject = varchar("google_subject", 64).nullable().uniqueIndex()
    val emailVerified = bool("email_verified").default(false)
    val createdAt = long("created_at")

    override val primaryKey = PrimaryKey(id)
}

/**
 * The latest one-time code per purpose and address (confirm an email, reset a password, sign in by
 * phone, answer a quote from the link page), stored only as an HMAC. [key] is "PURPOSE:address",
 * where the address is an email or a phone number.
 */
object EmailCodes : Table("email_codes") {
    val key = varchar("code_key", 280)
    val codeHash = varchar("code_hash", 64)
    val expiresAt = long("expires_at")
    val attempts = integer("attempts").default(0)
    val sentAt = long("sent_at")

    override val primaryKey = PrimaryKey(key)
}

/**
 * Customer app sessions. Like [RefreshTokens], but keyed by who signed in: their verified phone
 * number ("+919847012345") or email (see CustomerPrincipal).
 */
object CustomerRefreshTokens : Table("customer_auth_sessions") {
    val id = varchar("id", 36)
    val customerKey = varchar("customer_key", 254).index()
    val tokenHash = varchar("token_hash", 64).uniqueIndex()
    val expiresAt = long("expires_at")
    val revoked = bool("revoked").default(false)

    override val primaryKey = PrimaryKey(id)
}

/** Firebase Cloud Messaging tokens of the customer app, one row per installed app. */
object DeviceTokens : Table("customer_push_devices") {
    val token = varchar("token", 512)
    val customerKey = varchar("customer_key", 254).index()
    val platform = varchar("platform", 10)
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(token)
}

/** The customer's in-app inbox. Every push is also saved here, so nothing is lost if a push fails. */
object CustomerNotifications : Table("customer_inbox_items") {
    val id = varchar("id", 36)
    val customerKey = varchar("customer_key", 254).index()
    val kind = varchar("kind", 20)
    val title = varchar("title", 120)
    val body = varchar("body", 1000)
    val vehicleId = varchar("vehicle_id", 36).nullable()
    val createdAt = long("created_at")
    val readAt = long("read_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

/** Firebase Cloud Messaging tokens of staff apps (the mechanic app), one row per installed app. */
object StaffDeviceTokens : Table("staff_device_tokens") {
    val token = varchar("token", 512)
    val userId = varchar("user_id", 36).references(Users.id, onDelete = ReferenceOption.CASCADE).index()
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(token)
}

/** One visit of one vehicle, worked by one mechanic (see api/Jobs.kt for the steps). */
object Jobs : Table("jobs") {
    val id = varchar("id", 36)
    val branchId = varchar("branch_id", 36).references(Branches.id, onDelete = ReferenceOption.CASCADE).index()
    val vehicleId = varchar("vehicle_id", 36).references(Vehicles.id, onDelete = ReferenceOption.CASCADE).index()
    val mechanicId = varchar("mechanic_id", 36).references(Users.id).index()
    /** A [com.zeezaglobal.axleos.api.JobStage] name. */
    val stage = varchar("stage", 24)
    /** Unguessable id in the customer's link. */
    val linkToken = varchar("link_token", 64).uniqueIndex()
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(id)
}

/** Videos the mechanic recorded. The files live in the media folder, named by id. */
object JobVideos : Table("job_videos") {
    val id = varchar("id", 36)
    val jobId = varchar("job_id", 36).references(Jobs.id, onDelete = ReferenceOption.CASCADE).index()
    val kind = varchar("kind", 16)
    val fileName = varchar("file_name", 80)
    val sizeBytes = long("size_bytes")
    val createdAt = long("created_at")
    /** When it went to the customer; null while it's a draft. */
    val sentAt = long("sent_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

object Quotes : Table("quotes") {
    val id = varchar("id", 36)
    val jobId = varchar("job_id", 36).references(Jobs.id, onDelete = ReferenceOption.CASCADE).index()
    val version = integer("version")
    /** The line items as JSON (a list of api.QuoteItem). */
    val items = text("items")
    val note = varchar("note", 500).default("")
    val total = long("total")
    val status = varchar("status", 20)
    val customerComment = varchar("customer_comment", 500).default("")
    val createdAt = long("created_at")
    val respondedAt = long("responded_at").nullable()

    override val primaryKey = PrimaryKey(id)
}

/** A day and time the customer asked for a vehicle's next service (see api/Appointments.kt). */
object Appointments : Table("appointments") {
    val id = varchar("id", 36)
    val branchId = varchar("branch_id", 36).references(Branches.id, onDelete = ReferenceOption.CASCADE).index()
    val vehicleId = varchar("vehicle_id", 36).references(Vehicles.id, onDelete = ReferenceOption.CASCADE).index()
    /** The phone number or email the customer signed in with when booking. */
    val customerKey = varchar("customer_key", 254)
    /** "yyyy-MM-dd", the workshop's local day. Sorts as text. */
    val date = varchar("date", 10).index()
    /** "HH:mm". */
    val time = varchar("time", 5)
    val note = varchar("note", 500).default("")
    /** An [com.zeezaglobal.axleos.api.AppointmentStatus] name. */
    val status = varchar("status", 16)
    val staffNote = varchar("staff_note", 300).default("")
    val createdAt = long("created_at")
    val updatedAt = long("updated_at")

    override val primaryKey = PrimaryKey(id)
}
