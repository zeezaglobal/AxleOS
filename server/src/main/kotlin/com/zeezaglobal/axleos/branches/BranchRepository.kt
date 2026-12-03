package com.zeezaglobal.axleos.branches

import com.zeezaglobal.axleos.api.BranchDto
import com.zeezaglobal.axleos.db.Branches
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class BranchRepository {

    fun findById(id: String): BranchDto? =
        Branches.selectAll().where { Branches.id eq id }.singleOrNull()?.let(::toDto)

    fun listAll(): List<BranchDto> = Branches.selectAll().map(::toDto).sortedBy { it.name }

    fun listByIds(ids: Set<String>): List<BranchDto> =
        if (ids.isEmpty()) emptyList()
        else Branches.selectAll().where { Branches.id inList ids }.map(::toDto).sortedBy { it.name }

    /** Returns the ids from [ids] that don't exist. */
    fun missing(ids: Set<String>): Set<String> {
        if (ids.isEmpty()) return emptySet()
        val found = Branches.selectAll().where { Branches.id inList ids }.map { it[Branches.id] }.toSet()
        return ids - found
    }

    fun create(name: String, address: String): BranchDto {
        val id = UUID.randomUUID().toString()
        Branches.insert {
            it[Branches.id] = id
            it[Branches.name] = name.trim()
            it[Branches.address] = address.trim()
            it[Branches.createdAt] = System.currentTimeMillis()
        }
        return findById(id)!!
    }

    fun update(id: String, name: String, address: String) {
        Branches.update({ Branches.id eq id }) {
            it[Branches.name] = name.trim()
            it[Branches.address] = address.trim()
        }
    }

    private fun toDto(row: ResultRow) = BranchDto(
        id = row[Branches.id],
        name = row[Branches.name],
        address = row[Branches.address],
    )
}
