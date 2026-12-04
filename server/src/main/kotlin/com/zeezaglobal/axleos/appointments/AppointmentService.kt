package com.zeezaglobal.axleos.appointments

import com.zeezaglobal.axleos.api.APPOINTMENT_MAX_DAYS_AHEAD
import com.zeezaglobal.axleos.api.APPOINTMENT_TIMES
import com.zeezaglobal.axleos.api.AppointmentDto
import com.zeezaglobal.axleos.api.AppointmentStatus
import com.zeezaglobal.axleos.api.BookAppointmentRequest
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.UpdateAppointmentRequest
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.api.dateOfEpochDay
import com.zeezaglobal.axleos.api.epochDayOf
import com.zeezaglobal.axleos.api.formatAppointmentDate
import com.zeezaglobal.axleos.api.formatAppointmentTime
import com.zeezaglobal.axleos.auth.CustomerPrincipal
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.canAccessBranch
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.notifications.NotificationService
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.vehicles.VehicleRepository
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * Booking a vehicle's next service: the customer asks for a day and time from the app, staff confirm
 * or decline it from the dashboard, and the customer hears back by push and inbox.
 *
 * A vehicle has at most one active (requested or confirmed) appointment at a time.
 */
class AppointmentService(
    private val db: AppDatabase,
    private val appointments: AppointmentRepository,
    private val vehicles: VehicleRepository,
    private val customers: CustomerRepository,
    private val branches: BranchRepository,
    private val notifications: NotificationService,
    /** Today, as "yyyy-MM-dd"; a test can move it. */
    private val today: () -> String = { LocalDate.now(ZoneOffset.UTC).toString() },
) {

    // ---- Customer (app) ----

    /** Upcoming appointments on every vehicle recorded under the customer's phone number or email, soonest first. */
    suspend fun customerAppointments(customer: CustomerPrincipal): List<AppointmentDto> = db.query {
        val customerIds = customers.listForCustomerKey(customer.key).map { it.id }
        val vehicleIds = vehicles.listForCustomers(customerIds).map { it.id }
        toDtos(appointments.listForVehicles(vehicleIds, earliestDate()))
    }

    suspend fun book(customer: CustomerPrincipal, request: BookAppointmentRequest): AppointmentDto {
        val date = request.date.trim()
        val time = request.time.trim()
        val note = request.note.trim()
        val day = epochDayOf(date) ?: throw BadRequest("Pick a day for the appointment")
        val first = epochDayOf(earliestDate())!!
        if (day < first) throw BadRequest("Pick a day from today onwards")
        if (day > first + APPOINTMENT_MAX_DAYS_AHEAD + 1) throw BadRequest("Book at most $APPOINTMENT_MAX_DAYS_AHEAD days ahead")
        if (time !in APPOINTMENT_TIMES) throw BadRequest("Pick a time between ${APPOINTMENT_TIMES.first()} and ${APPOINTMENT_TIMES.last()}")
        if (note.length > NOTE_MAX) throw BadRequest("Keep the note under $NOTE_MAX characters")

        return db.query {
            val vehicle = vehicles.findById(request.vehicleId)
            if (vehicle == null || !belongsTo(vehicle, customer)) throw NotFound("Vehicle not found")
            val active = appointments.listForVehicles(listOf(vehicle.id), earliestDate()).firstOrNull { it.status.isActive }
            if (active != null) {
                throw Conflict(
                    "${vehicle.registrationNumber} already has an appointment on ${formatAppointmentDate(active.date)}. Cancel it to pick another time.",
                )
            }
            toDto(appointments.create(vehicle.branchId, vehicle.id, customer.key, date, time, note))
        }
    }

    suspend fun cancel(customer: CustomerPrincipal, id: String): AppointmentDto = db.query {
        val record = appointments.findById(id)
        val vehicle = record?.let { vehicles.findById(it.vehicleId) }
        if (record == null || vehicle == null || !belongsTo(vehicle, customer)) throw NotFound("Appointment not found")
        if (!record.status.isActive) throw Conflict("This appointment is already ${record.status.displayName.lowercase()}")
        appointments.setStatus(record.id, AppointmentStatus.CANCELLED)
        toDto(appointments.findById(record.id)!!)
    }

    // ---- Staff ----

    /** Upcoming appointments in one branch or every branch the caller can see, soonest first. */
    suspend fun list(actor: UserPrincipal, branchId: String?): List<AppointmentDto> {
        actor.require(Permission.VEHICLE_READ)
        branchId?.let(actor::requireBranchAccess)
        return db.query {
            val scope = when {
                branchId != null -> setOf(branchId)
                actor.role.isGlobal -> null
                else -> actor.branchIds
            }
            toDtos(appointments.listInBranches(scope, earliestDate()))
        }
    }

    /** Confirms or declines an appointment the customer asked for, and tells them. */
    suspend fun update(actor: UserPrincipal, id: String, request: UpdateAppointmentRequest): AppointmentDto {
        actor.require(Permission.JOB_ASSIGN)
        if (request.status != AppointmentStatus.CONFIRMED && request.status != AppointmentStatus.DECLINED) {
            throw BadRequest("Confirm or decline the appointment")
        }
        val note = request.note.trim()
        if (note.length > STAFF_NOTE_MAX) throw BadRequest("Keep the note under $STAFF_NOTE_MAX characters")
        val (dto, customerKeys) = db.query {
            val record = appointments.findById(id)
            if (record == null || !actor.canAccessBranch(record.branchId)) throw NotFound("Appointment not found")
            if (!record.status.isActive) throw Conflict("The customer ${if (record.status == AppointmentStatus.CANCELLED) "cancelled" else "was already told about"} this appointment")
            appointments.setStatus(record.id, request.status, note)
            val vehicle = vehicles.findById(record.vehicleId)!!
            toDto(appointments.findById(record.id)!!) to listOf(vehicle.customerPhone, vehicle.customerEmail.lowercase(), record.customerKey)
                .filter { it.isNotBlank() }.distinct()
        }
        val whenText = "${formatAppointmentDate(dto.date)} at ${formatAppointmentTime(dto.time)}"
        val (title, body) = if (dto.status == AppointmentStatus.CONFIRMED) {
            "Service booked for ${dto.registrationNumber}" to "${dto.workshopName} confirmed your appointment on $whenText."
        } else {
            "Appointment not available" to "${dto.workshopName} can't take ${dto.registrationNumber} on $whenText. Please pick another time in the app."
        }
        // ANNOUNCEMENT ("From your workshop"): older app versions don't know any newer kind.
        notifications.notify(
            customerKeys, NotificationKind.ANNOUNCEMENT,
            title = title.take(120),
            body = (if (note.isNotEmpty()) "$body\n$note" else body).take(1000),
            vehicleId = dto.vehicleId,
            extra = mapOf("appointmentId" to dto.id),
        )
        return dto
    }

    // ---- Helpers ----

    /** Yesterday in UTC: never earlier than the workshop's own today, whatever its time zone. */
    private fun earliestDate(): String = dateOfEpochDay(epochDayOf(today())!! - 1)

    private fun belongsTo(vehicle: VehicleDto, customer: CustomerPrincipal): Boolean =
        customer.key == vehicle.customerPhone || customer.key == vehicle.customerEmail.lowercase()

    /** Call inside a transaction. */
    private fun toDto(record: AppointmentRecord): AppointmentDto = toDtos(listOf(record)).single()

    /** Call inside a transaction. */
    private fun toDtos(records: List<AppointmentRecord>): List<AppointmentDto> {
        if (records.isEmpty()) return emptyList()
        val workshopNames = branches.listByIds(records.map { it.branchId }.toSet()).associate { it.id to it.name }
        val vehicleById = records.map { it.vehicleId }.distinct().mapNotNull(vehicles::findById).associateBy { it.id }
        return records.mapNotNull { record ->
            val vehicle = vehicleById[record.vehicleId] ?: return@mapNotNull null
            AppointmentDto(
                id = record.id,
                branchId = record.branchId,
                workshopName = workshopNames[record.branchId].orEmpty(),
                vehicleId = record.vehicleId,
                registrationNumber = vehicle.registrationNumber,
                vehicleName = "${vehicle.make} ${vehicle.model}".trim(),
                customerName = vehicle.customerName,
                customerPhone = vehicle.customerPhone,
                date = record.date,
                time = record.time,
                note = record.note,
                status = record.status,
                staffNote = record.staffNote,
                createdAt = record.createdAt,
                updatedAt = record.updatedAt,
            )
        }
    }

    private companion object {
        const val NOTE_MAX = 500
        const val STAFF_NOTE_MAX = 300
    }
}
