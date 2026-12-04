package com.zeezaglobal.axleos.vehicles

import com.zeezaglobal.axleos.api.CreateVehicleRequest
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.UpdateVehicleStatusRequest
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.canAccessBranch
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.customers.CustomerService
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.notifications.NotificationService
import com.zeezaglobal.axleos.notifications.customerKeys
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Validation

class VehicleService(
    private val db: AppDatabase,
    private val vehicles: VehicleRepository,
    private val customerService: CustomerService,
    private val customers: CustomerRepository,
    private val branches: BranchRepository,
    private val notifications: NotificationService,
) {
    /** Vehicles of one customer, one branch, or every branch the caller can see. */
    suspend fun list(actor: UserPrincipal, branchId: String?, customerId: String?): List<VehicleDto> {
        actor.require(Permission.VEHICLE_READ)
        branchId?.let(actor::requireBranchAccess)
        return db.query {
            when {
                customerId != null -> {
                    customerService.findVisible(actor, customerId)
                    vehicles.listForCustomer(customerId)
                }
                branchId != null -> vehicles.listInBranches(setOf(branchId))
                actor.role.isGlobal -> vehicles.listAll()
                else -> vehicles.listInBranches(actor.branchIds)
            }
        }
    }

    suspend fun get(actor: UserPrincipal, id: String): VehicleDto {
        actor.require(Permission.VEHICLE_READ)
        return db.query {
            val vehicle = vehicles.findById(id)
            if (vehicle == null || !actor.canAccessBranch(vehicle.branchId)) throw NotFound("Vehicle not found")
            vehicle
        }
    }

    /** Adds a vehicle to a customer; it goes in the customer's branch. */
    suspend fun create(actor: UserPrincipal, request: CreateVehicleRequest): VehicleDto {
        actor.require(Permission.VEHICLE_CREATE)
        val registration = Validation.normalizeRegistration(request.registrationNumber)
        val make = request.make.trim()
        val model = request.model.trim()
        val color = request.color.trim()
        Validation.registration(registration)
        Validation.shortText("Make", make, max = 60)
        Validation.shortText("Model", model, max = 60)
        if (color.length > 30) throw BadRequest("Color must be at most 30 characters")
        request.year?.let { if (it !in 1900..2100) throw BadRequest("Year must be between 1900 and 2100") }

        return db.query {
            val customer = customerService.findVisible(actor, request.customerId)
            actor.requireBranchAccess(customer.branchId)
            if (vehicles.findByRegistration(customer.branchId, registration) != null) {
                throw Conflict("A vehicle with registration $registration already exists in this branch")
            }
            vehicles.create(customer.branchId, customer.id, registration, make, model, request.year, color)
        }
    }

    /** Moves a vehicle through the workshop (inspection, in service, ready...) and tells its owner. */
    suspend fun updateStatus(actor: UserPrincipal, id: String, request: UpdateVehicleStatusRequest): VehicleDto {
        actor.require(Permission.VEHICLE_UPDATE_STATUS)
        val note = request.note.trim()
        if (note.length > 300) throw BadRequest("Note must be at most 300 characters")

        val (vehicle, keys, workshop) = db.query {
            val current = vehicles.findById(id)
            if (current == null || !actor.canAccessBranch(current.branchId)) throw NotFound("Vehicle not found")
            vehicles.updateStatus(id, request.status, note)
            Triple(
                vehicles.findById(id)!!,
                customers.findById(current.customerId)?.let(::customerKeys).orEmpty(),
                branches.findById(current.branchId)?.name,
            )
        }
        if (keys.isNotEmpty()) {
            val body = buildString {
                append(request.status.customerMessage)
                if (note.isNotEmpty()) append("\nNote: ").append(note)
                workshop?.let { append("\n— ").append(it) }
            }
            notifications.notify(
                keys,
                NotificationKind.VEHICLE_STATUS,
                title = "${vehicle.registrationNumber} · ${request.status.displayName}",
                body = body.take(1000),
                vehicleId = vehicle.id,
            )
        }
        return vehicle
    }
}
