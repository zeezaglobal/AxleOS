package com.zeezaglobal.axleos.vehicles

import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.api.VehicleStatus
import com.zeezaglobal.axleos.db.Customers
import com.zeezaglobal.axleos.db.Vehicles
import org.jetbrains.exposed.v1.core.JoinType
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class VehicleRepository {

    private val withCustomer get() = Vehicles.join(Customers, JoinType.INNER, Vehicles.customerId, Customers.id)

    fun findById(id: String): VehicleDto? = list(Vehicles.id eq id).singleOrNull()

    fun listAll(): List<VehicleDto> = list(null)

    fun listInBranches(branchIds: Set<String>): List<VehicleDto> =
        if (branchIds.isEmpty()) emptyList() else list(Vehicles.branchId inList branchIds)

    fun listForCustomer(customerId: String): List<VehicleDto> = list(Vehicles.customerId eq customerId)

    fun listForCustomers(customerIds: Collection<String>): List<VehicleDto> =
        if (customerIds.isEmpty()) emptyList() else list(Vehicles.customerId inList customerIds)

    fun findByRegistration(branchId: String, registrationNumber: String): VehicleDto? =
        list(Vehicles.registrationNumber eq registrationNumber).firstOrNull { it.branchId == branchId }

    fun create(
        branchId: String,
        customerId: String,
        registrationNumber: String,
        make: String,
        model: String,
        year: Int?,
        color: String,
    ): VehicleDto {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        Vehicles.insert {
            it[Vehicles.id] = id
            it[Vehicles.branchId] = branchId
            it[Vehicles.customerId] = customerId
            it[Vehicles.registrationNumber] = registrationNumber
            it[Vehicles.make] = make
            it[Vehicles.model] = model
            it[Vehicles.year] = year
            it[Vehicles.color] = color
            it[Vehicles.createdAt] = now
            it[Vehicles.status] = VehicleStatus.CHECKED_IN.name
            it[Vehicles.statusUpdatedAt] = now
        }
        return findById(id)!!
    }

    fun updateStatus(id: String, status: VehicleStatus, note: String) {
        Vehicles.update({ Vehicles.id eq id }) {
            it[Vehicles.status] = status.name
            it[Vehicles.statusNote] = note
            it[Vehicles.statusUpdatedAt] = System.currentTimeMillis()
        }
    }

    /** Newest first. */
    private fun list(where: Op<Boolean>?): List<VehicleDto> {
        val query = withCustomer.selectAll()
        if (where != null) query.where(where)
        return query.map(::toDto).sortedByDescending { it.createdAt }
    }

    private fun toDto(row: ResultRow) = VehicleDto(
        id = row[Vehicles.id],
        branchId = row[Vehicles.branchId],
        customerId = row[Vehicles.customerId],
        customerName = row[Customers.name],
        customerPhone = row[Customers.phone],
        customerEmail = row[Customers.email],
        registrationNumber = row[Vehicles.registrationNumber],
        make = row[Vehicles.make],
        model = row[Vehicles.model],
        year = row[Vehicles.year],
        color = row[Vehicles.color],
        createdAt = row[Vehicles.createdAt],
        status = VehicleStatus.entries.firstOrNull { it.name == row[Vehicles.status] } ?: VehicleStatus.CHECKED_IN,
        statusNote = row[Vehicles.statusNote],
        statusUpdatedAt = row[Vehicles.statusUpdatedAt],
    )
}
