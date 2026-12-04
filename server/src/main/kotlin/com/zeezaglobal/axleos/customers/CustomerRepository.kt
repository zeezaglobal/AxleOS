package com.zeezaglobal.axleos.customers

import com.zeezaglobal.axleos.api.CustomerDto
import com.zeezaglobal.axleos.db.Customers
import com.zeezaglobal.axleos.db.Vehicles
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.Query
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class CustomerRepository {

    fun findById(id: String): CustomerDto? =
        toDtos(Customers.selectAll().where { Customers.id eq id }).singleOrNull()

    fun listAll(): List<CustomerDto> = toDtos(Customers.selectAll())

    fun listInBranches(branchIds: Set<String>): List<CustomerDto> =
        if (branchIds.isEmpty()) emptyList()
        else toDtos(Customers.selectAll().where { Customers.branchId inList branchIds })

    /** The same person at every workshop that has their number. */
    fun listByPhone(phone: String): List<CustomerDto> = toDtos(Customers.selectAll().where { Customers.phone eq phone })

    /** Everyone a signed-in customer may see: records with their phone number or email (see CustomerPrincipal). */
    fun listForCustomerKey(key: String): List<CustomerDto> = if ('@' in key) listByEmail(key) else listByPhone(key)

    /** The same person at every workshop that has their (lowercase) email. */
    fun listByEmail(email: String): List<CustomerDto> =
        if (email.isBlank()) emptyList() else toDtos(Customers.selectAll().where { Customers.email eq email })

    fun findByPhone(branchId: String, phone: String): CustomerDto? =
        listInBranches(setOf(branchId)).firstOrNull { it.phone == phone }

    fun create(branchId: String, name: String, phone: String, email: String): CustomerDto {
        val id = UUID.randomUUID().toString()
        Customers.insert {
            it[Customers.id] = id
            it[Customers.branchId] = branchId
            it[Customers.name] = name
            it[Customers.phone] = phone
            it[Customers.email] = email
            it[Customers.createdAt] = System.currentTimeMillis()
        }
        return findById(id)!!
    }

    fun update(id: String, name: String, phone: String, email: String) {
        Customers.update({ Customers.id eq id }) {
            it[Customers.name] = name
            it[Customers.phone] = phone
            it[Customers.email] = email
        }
    }

    /** Newest first, each with how many vehicles they have. */
    private fun toDtos(query: Query): List<CustomerDto> {
        val rows = query.toList()
        if (rows.isEmpty()) return emptyList()
        val ids = rows.map { it[Customers.id] }
        val vehicleCounts = Vehicles.selectAll().where { Vehicles.customerId inList ids }
            .groupingBy { it[Vehicles.customerId] }.eachCount()
        return rows.map { toDto(it, vehicleCounts[it[Customers.id]] ?: 0) }.sortedByDescending { it.createdAt }
    }

    private fun toDto(row: ResultRow, vehicleCount: Int) = CustomerDto(
        id = row[Customers.id],
        branchId = row[Customers.branchId],
        name = row[Customers.name],
        phone = row[Customers.phone],
        email = row[Customers.email],
        vehicleCount = vehicleCount,
        createdAt = row[Customers.createdAt],
    )
}
