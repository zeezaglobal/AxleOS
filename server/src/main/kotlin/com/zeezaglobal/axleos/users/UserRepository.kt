package com.zeezaglobal.axleos.users

import com.zeezaglobal.axleos.api.UserDto
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.db.UserBranches
import com.zeezaglobal.axleos.db.Users
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.batchInsert
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

data class UserRecord(
    val id: String,
    val email: String,
    val passwordHash: String,
    val name: String,
    val role: Role,
    val active: Boolean,
    val branchIds: Set<String>,
) {
    fun toDto() = UserDto(
        id = id,
        email = email,
        name = name,
        role = role,
        branchIds = branchIds.sorted(),
        active = active,
    )
}

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class UserRepository {

    fun count(): Long = Users.selectAll().count()

    fun findById(id: String): UserRecord? =
        Users.selectAll().where { Users.id eq id }.singleOrNull()?.let { toRecord(it, branchIdsOf(id)) }

    fun findByEmail(email: String): UserRecord? =
        Users.selectAll().where { Users.email eq normalizeEmail(email) }.singleOrNull()
            ?.let { toRecord(it, branchIdsOf(it[Users.id])) }

    fun listAll(): List<UserRecord> = withBranches(Users.selectAll().toList())

    /** Users that belong to at least one of [branchIds]. */
    fun listInBranches(branchIds: Set<String>): List<UserRecord> {
        if (branchIds.isEmpty()) return emptyList()
        val userIds = UserBranches.selectAll()
            .where { UserBranches.branchId inList branchIds }
            .map { it[UserBranches.userId] }
            .distinct()
        if (userIds.isEmpty()) return emptyList()
        return withBranches(Users.selectAll().where { Users.id inList userIds }.toList())
    }

    fun create(email: String, passwordHash: String, name: String, role: Role, branchIds: Set<String>): UserRecord {
        val id = UUID.randomUUID().toString()
        Users.insert {
            it[Users.id] = id
            it[Users.email] = normalizeEmail(email)
            it[Users.passwordHash] = passwordHash
            it[Users.name] = name.trim()
            it[Users.role] = role.name
            it[Users.active] = true
            it[Users.createdAt] = System.currentTimeMillis()
        }
        setBranches(id, branchIds)
        return findById(id)!!
    }

    fun update(id: String, name: String, role: Role, active: Boolean, branchIds: Set<String>) {
        Users.update({ Users.id eq id }) {
            it[Users.name] = name.trim()
            it[Users.role] = role.name
            it[Users.active] = active
        }
        setBranches(id, branchIds)
    }

    fun setPasswordHash(id: String, passwordHash: String) {
        Users.update({ Users.id eq id }) { it[Users.passwordHash] = passwordHash }
    }

    private fun setBranches(userId: String, branchIds: Set<String>) {
        UserBranches.deleteWhere { UserBranches.userId eq userId }
        UserBranches.batchInsert(branchIds) { branchId ->
            this[UserBranches.userId] = userId
            this[UserBranches.branchId] = branchId
        }
    }

    private fun branchIdsOf(userId: String): Set<String> =
        UserBranches.selectAll().where { UserBranches.userId eq userId }.map { it[UserBranches.branchId] }.toSet()

    private fun withBranches(rows: List<ResultRow>): List<UserRecord> {
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it[Users.id] }
        val branchesByUser = UserBranches.selectAll()
            .where { UserBranches.userId inList ids }
            .groupBy({ it[UserBranches.userId] }, { it[UserBranches.branchId] })
        return rows.map { toRecord(it, branchesByUser[it[Users.id]].orEmpty().toSet()) }
            .sortedBy { it.email }
    }

    private fun toRecord(row: ResultRow, branchIds: Set<String>) = UserRecord(
        id = row[Users.id],
        email = row[Users.email],
        passwordHash = row[Users.passwordHash],
        name = row[Users.name],
        role = Role.valueOf(row[Users.role]),
        active = row[Users.active],
        branchIds = branchIds,
    )

    companion object {
        fun normalizeEmail(email: String): String = email.trim().lowercase()
    }
}
