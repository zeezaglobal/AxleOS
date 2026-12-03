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

    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex(branchId, registrationNumber)
    }
}

/** The latest one-time sign-in code per phone, stored only as an HMAC. */
object PhoneCodes : Table("phone_codes") {
    val phone = varchar("phone", 16)
    val codeHash = varchar("code_hash", 64)
    val expiresAt = long("expires_at")
    val attempts = integer("attempts").default(0)
    val sentAt = long("sent_at")

    override val primaryKey = PrimaryKey(phone)
}

/** Customer app sessions. Like [RefreshTokens], but keyed by the customer's verified phone. */
object CustomerRefreshTokens : Table("customer_refresh_tokens") {
    val id = varchar("id", 36)
    val phone = varchar("phone", 16).index()
    val tokenHash = varchar("token_hash", 64).uniqueIndex()
    val expiresAt = long("expires_at")
    val revoked = bool("revoked").default(false)

    override val primaryKey = PrimaryKey(id)
}
