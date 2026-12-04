package com.zeezaglobal.axleos.customerapp

import com.zeezaglobal.axleos.db.CustomerAccounts
import com.zeezaglobal.axleos.db.CustomerRefreshTokens
import com.zeezaglobal.axleos.db.EmailCodes
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

data class CustomerAccountRecord(
    val id: String,
    val email: String,
    val name: String,
    val passwordHash: String?,
    val googleSubject: String?,
    val emailVerified: Boolean,
)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class CustomerAccountRepository {
    fun findByEmail(email: String): CustomerAccountRecord? =
        CustomerAccounts.selectAll().where { CustomerAccounts.email eq email }.singleOrNull()?.let(::toRecord)

    fun findByGoogleSubject(subject: String): CustomerAccountRecord? =
        CustomerAccounts.selectAll().where { CustomerAccounts.googleSubject eq subject }.singleOrNull()?.let(::toRecord)

    fun create(email: String, name: String, passwordHash: String?, googleSubject: String?, emailVerified: Boolean): CustomerAccountRecord {
        val id = UUID.randomUUID().toString()
        CustomerAccounts.insert {
            it[CustomerAccounts.id] = id
            it[CustomerAccounts.email] = email
            it[CustomerAccounts.name] = name
            it[CustomerAccounts.passwordHash] = passwordHash
            it[CustomerAccounts.googleSubject] = googleSubject
            it[CustomerAccounts.emailVerified] = emailVerified
            it[CustomerAccounts.createdAt] = System.currentTimeMillis()
        }
        return findByEmail(email)!!
    }

    /** Signing up again before confirming: the new name and password replace the old ones. */
    fun updateUnverified(id: String, name: String, passwordHash: String) {
        CustomerAccounts.update({ CustomerAccounts.id eq id }) {
            it[CustomerAccounts.name] = name
            it[CustomerAccounts.passwordHash] = passwordHash
        }
    }

    fun markVerified(id: String) {
        CustomerAccounts.update({ CustomerAccounts.id eq id }) { it[CustomerAccounts.emailVerified] = true }
    }

    fun setPasswordHash(id: String, passwordHash: String?) {
        CustomerAccounts.update({ CustomerAccounts.id eq id }) { it[CustomerAccounts.passwordHash] = passwordHash }
    }

    fun linkGoogle(id: String, subject: String, name: String?) {
        CustomerAccounts.update({ CustomerAccounts.id eq id }) {
            it[CustomerAccounts.googleSubject] = subject
            it[CustomerAccounts.emailVerified] = true
            if (!name.isNullOrBlank()) it[CustomerAccounts.name] = name
        }
    }

    fun delete(id: String) {
        CustomerAccounts.deleteWhere { CustomerAccounts.id eq id }
    }

    private fun toRecord(row: ResultRow) = CustomerAccountRecord(
        id = row[CustomerAccounts.id],
        email = row[CustomerAccounts.email],
        name = row[CustomerAccounts.name],
        passwordHash = row[CustomerAccounts.passwordHash],
        googleSubject = row[CustomerAccounts.googleSubject],
        emailVerified = row[CustomerAccounts.emailVerified],
    )
}

/** What a one-time code is for. Each purpose has its own code, so one can't be used for another. */
enum class CodePurpose { VERIFY_EMAIL, RESET_PASSWORD, PHONE_SIGN_IN, ANSWER_QUOTE }

data class EmailCodeRecord(val codeHash: String, val expiresAt: Long, val attempts: Int, val sentAt: Long)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class EmailCodeRepository {
    fun find(purpose: CodePurpose, email: String): EmailCodeRecord? =
        EmailCodes.selectAll().where { EmailCodes.key eq key(purpose, email) }.singleOrNull()?.let {
            EmailCodeRecord(it[EmailCodes.codeHash], it[EmailCodes.expiresAt], it[EmailCodes.attempts], it[EmailCodes.sentAt])
        }

    /** Replaces any earlier code for this purpose and address, so only the newest one works. */
    fun replace(purpose: CodePurpose, email: String, codeHash: String, expiresAt: Long, sentAt: Long) {
        delete(purpose, email)
        EmailCodes.insert {
            it[EmailCodes.key] = key(purpose, email)
            it[EmailCodes.codeHash] = codeHash
            it[EmailCodes.expiresAt] = expiresAt
            it[EmailCodes.attempts] = 0
            it[EmailCodes.sentAt] = sentAt
        }
    }

    fun recordFailedAttempt(purpose: CodePurpose, email: String, attempts: Int) {
        EmailCodes.update({ EmailCodes.key eq key(purpose, email) }) { it[EmailCodes.attempts] = attempts }
    }

    fun delete(purpose: CodePurpose, email: String) {
        EmailCodes.deleteWhere { EmailCodes.key eq key(purpose, email) }
    }

    private fun key(purpose: CodePurpose, email: String) = "${purpose.name}:$email"
}

/** [customerKey]: the phone number or email the customer signed in with. */
data class CustomerRefreshTokenRecord(val id: String, val customerKey: String, val expiresAt: Long, val revoked: Boolean)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class CustomerRefreshTokenRepository {
    fun create(customerKey: String, tokenHash: String, expiresAt: Long) {
        CustomerRefreshTokens.insert {
            it[CustomerRefreshTokens.id] = UUID.randomUUID().toString()
            it[CustomerRefreshTokens.customerKey] = customerKey
            it[CustomerRefreshTokens.tokenHash] = tokenHash
            it[CustomerRefreshTokens.expiresAt] = expiresAt
            it[CustomerRefreshTokens.revoked] = false
        }
    }

    fun findByHash(tokenHash: String): CustomerRefreshTokenRecord? =
        CustomerRefreshTokens.selectAll().where { CustomerRefreshTokens.tokenHash eq tokenHash }.singleOrNull()?.let {
            CustomerRefreshTokenRecord(
                it[CustomerRefreshTokens.id],
                it[CustomerRefreshTokens.customerKey],
                it[CustomerRefreshTokens.expiresAt],
                it[CustomerRefreshTokens.revoked],
            )
        }

    fun revoke(id: String) {
        CustomerRefreshTokens.update({ CustomerRefreshTokens.id eq id }) { it[CustomerRefreshTokens.revoked] = true }
    }

    fun revokeAllFor(customerKey: String) {
        CustomerRefreshTokens.update({ CustomerRefreshTokens.customerKey eq customerKey }) { it[CustomerRefreshTokens.revoked] = true }
    }
}
