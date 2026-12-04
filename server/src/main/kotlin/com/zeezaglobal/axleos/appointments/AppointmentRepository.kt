package com.zeezaglobal.axleos.appointments

import com.zeezaglobal.axleos.api.AppointmentStatus
import com.zeezaglobal.axleos.db.Appointments
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.greaterEq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

data class AppointmentRecord(
    val id: String,
    val branchId: String,
    val vehicleId: String,
    val customerKey: String,
    val date: String,
    val time: String,
    val note: String,
    val status: AppointmentStatus,
    val staffNote: String,
    val createdAt: Long,
    val updatedAt: Long,
)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class AppointmentRepository {

    fun findById(id: String): AppointmentRecord? = list(Appointments.id eq id).singleOrNull()

    /** On or after [fromDate] ("yyyy-MM-dd"), soonest first. */
    fun listForVehicles(vehicleIds: Collection<String>, fromDate: String): List<AppointmentRecord> =
        if (vehicleIds.isEmpty()) emptyList()
        else list((Appointments.vehicleId inList vehicleIds) and (Appointments.date greaterEq fromDate))

    /** On or after [fromDate]; every branch when [branchIds] is null. */
    fun listInBranches(branchIds: Set<String>?, fromDate: String): List<AppointmentRecord> = when {
        branchIds == null -> list(Appointments.date greaterEq fromDate)
        branchIds.isEmpty() -> emptyList()
        else -> list((Appointments.branchId inList branchIds) and (Appointments.date greaterEq fromDate))
    }

    fun create(branchId: String, vehicleId: String, customerKey: String, date: String, time: String, note: String): AppointmentRecord {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        Appointments.insert {
            it[Appointments.id] = id
            it[Appointments.branchId] = branchId
            it[Appointments.vehicleId] = vehicleId
            it[Appointments.customerKey] = customerKey
            it[Appointments.date] = date
            it[Appointments.time] = time
            it[Appointments.note] = note
            it[Appointments.status] = AppointmentStatus.REQUESTED.name
            it[Appointments.createdAt] = now
            it[Appointments.updatedAt] = now
        }
        return findById(id)!!
    }

    fun setStatus(id: String, status: AppointmentStatus, staffNote: String? = null) {
        Appointments.update({ Appointments.id eq id }) {
            it[Appointments.status] = status.name
            staffNote?.let { note -> it[Appointments.staffNote] = note }
            it[Appointments.updatedAt] = System.currentTimeMillis()
        }
    }

    private fun list(where: Op<Boolean>): List<AppointmentRecord> =
        Appointments.selectAll().where(where).map(::toRecord).sortedWith(compareBy({ it.date }, { it.time }))

    private fun toRecord(row: ResultRow) = AppointmentRecord(
        id = row[Appointments.id],
        branchId = row[Appointments.branchId],
        vehicleId = row[Appointments.vehicleId],
        customerKey = row[Appointments.customerKey],
        date = row[Appointments.date],
        time = row[Appointments.time],
        note = row[Appointments.note],
        status = AppointmentStatus.valueOf(row[Appointments.status]),
        staffNote = row[Appointments.staffNote],
        createdAt = row[Appointments.createdAt],
        updatedAt = row[Appointments.updatedAt],
    )
}
