package com.zeezaglobal.axleos.api

import kotlinx.serialization.Serializable

/**
 * Where a vehicle is in its visit to the workshop. Staff move it along; each change is pushed
 * to the customer's phone with [customerMessage].
 */
@Serializable
enum class VehicleStatus(val displayName: String, val customerMessage: String) {
    CHECKED_IN("Checked in", "Your vehicle has been checked in."),
    INSPECTION("Inspection", "We're inspecting your vehicle."),
    WAITING_FOR_PARTS("Waiting for parts", "We're waiting for parts for your vehicle."),
    IN_SERVICE("In service", "Your vehicle is being serviced."),
    QUALITY_CHECK("Quality check", "Service is done; we're doing a final quality check."),
    READY("Ready for pickup", "Your vehicle is ready for pickup."),
    DELIVERED("Delivered", "Your vehicle has been handed over. Thank you!"),
}
