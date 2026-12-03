package com.zeezaglobal.axleos.auth

import com.zeezaglobal.axleos.db.RefreshTokens
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

data class RefreshTokenRecord(
    val id: String,
    val userId: String,
    val expiresAt: Long,
    val revoked: Boolean,
)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class RefreshTokenRepository {

    fun create(userId: String, tokenHash: String, expiresAt: Long) {
        RefreshTokens.insert {
            it[RefreshTokens.id] = UUID.randomUUID().toString()
            it[RefreshTokens.userId] = userId
            it[RefreshTokens.tokenHash] = tokenHash
            it[RefreshTokens.expiresAt] = expiresAt
            it[RefreshTokens.revoked] = false
        }
    }

    fun findByHash(tokenHash: String): RefreshTokenRecord? =
        RefreshTokens.selectAll().where { RefreshTokens.tokenHash eq tokenHash }.singleOrNull()?.let {
            RefreshTokenRecord(
                id = it[RefreshTokens.id],
                userId = it[RefreshTokens.userId],
                expiresAt = it[RefreshTokens.expiresAt],
                revoked = it[RefreshTokens.revoked],
            )
        }

    fun revoke(id: String) {
        RefreshTokens.update({ RefreshTokens.id eq id }) { it[RefreshTokens.revoked] = true }
    }

    fun revokeAllForUser(userId: String) {
        RefreshTokens.update({ RefreshTokens.userId eq userId }) { it[RefreshTokens.revoked] = true }
    }
}
