package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.db.CustomerRefreshTokens
import com.zeezaglobal.axleos.db.PhoneCodes
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

data class PhoneCodeRecord(val phone: String, val codeHash: String, val expiresAt: Long, val attempts: Int, val sentAt: Long)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class PhoneCodeRepository {
    fun find(phone: String): PhoneCodeRecord? =
        PhoneCodes.selectAll().where { PhoneCodes.phone eq phone }.singleOrNull()?.let {
            PhoneCodeRecord(it[PhoneCodes.phone], it[PhoneCodes.codeHash], it[PhoneCodes.expiresAt], it[PhoneCodes.attempts], it[PhoneCodes.sentAt])
        }

    /** Replaces any earlier code for this phone, so only the newest one works. */
    fun replace(phone: String, codeHash: String, expiresAt: Long, sentAt: Long) {
        delete(phone)
        PhoneCodes.insert {
            it[PhoneCodes.phone] = phone
            it[PhoneCodes.codeHash] = codeHash
            it[PhoneCodes.expiresAt] = expiresAt
            it[PhoneCodes.attempts] = 0
            it[PhoneCodes.sentAt] = sentAt
        }
    }

    fun recordFailedAttempt(phone: String, attempts: Int) {
        PhoneCodes.update({ PhoneCodes.phone eq phone }) { it[PhoneCodes.attempts] = attempts }
    }

    fun delete(phone: String) {
        PhoneCodes.deleteWhere { PhoneCodes.phone eq phone }
    }
}

data class CustomerRefreshTokenRecord(val id: String, val phone: String, val expiresAt: Long, val revoked: Boolean)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class CustomerRefreshTokenRepository {
    fun create(phone: String, tokenHash: String, expiresAt: Long) {
        CustomerRefreshTokens.insert {
            it[CustomerRefreshTokens.id] = UUID.randomUUID().toString()
            it[CustomerRefreshTokens.phone] = phone
            it[CustomerRefreshTokens.tokenHash] = tokenHash
            it[CustomerRefreshTokens.expiresAt] = expiresAt
            it[CustomerRefreshTokens.revoked] = false
        }
    }

    fun findByHash(tokenHash: String): CustomerRefreshTokenRecord? =
        CustomerRefreshTokens.selectAll().where { CustomerRefreshTokens.tokenHash eq tokenHash }.singleOrNull()?.let {
            CustomerRefreshTokenRecord(
                it[CustomerRefreshTokens.id],
                it[CustomerRefreshTokens.phone],
                it[CustomerRefreshTokens.expiresAt],
                it[CustomerRefreshTokens.revoked],
            )
        }

    fun revoke(id: String) {
        CustomerRefreshTokens.update({ CustomerRefreshTokens.id eq id }) { it[CustomerRefreshTokens.revoked] = true }
    }

    fun revokeAllForPhone(phone: String) {
        CustomerRefreshTokens.update({ CustomerRefreshTokens.phone eq phone }) { it[CustomerRefreshTokens.revoked] = true }
    }
}
