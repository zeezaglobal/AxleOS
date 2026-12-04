package com.zeezaglobal.axleos.api

import kotlinx.serialization.Serializable

/**
 * Service appointments: the customer asks for a day and time for a vehicle's next service from the
 * app, and the workshop confirms or declines it.
 *
 * [date] and [time] are the workshop's local day and time ("2026-12-10", "10:30"), not an instant:
 * workshops and their customers share a town, so there's no time zone to convert.
 */
@Serializable
enum class AppointmentStatus(val displayName: String) {
    /** Waiting for the workshop. */
    REQUESTED("Requested"),
    CONFIRMED("Confirmed"),
    /** The workshop can't take it; [AppointmentDto.staffNote] usually says why. */
    DECLINED("Declined"),
    /** The customer cancelled it. */
    CANCELLED("Cancelled");

    /** Still going ahead (or may be). */
    val isActive: Boolean get() = this == REQUESTED || this == CONFIRMED
}

@Serializable
data class AppointmentDto(
    val id: String,
    val branchId: String,
    val workshopName: String,
    val vehicleId: String,
    val registrationNumber: String,
    /** "Maruti Swift". */
    val vehicleName: String,
    val customerName: String,
    val customerPhone: String,
    /** "yyyy-MM-dd". */
    val date: String,
    /** "HH:mm", 24-hour. */
    val time: String,
    /** What the customer says the vehicle needs. */
    val note: String = "",
    val status: AppointmentStatus,
    /** From the workshop, with a confirmation or decline. */
    val staffNote: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

/** The customer asks for [date] at [time] (see [AppointmentDto]). */
@Serializable
data class BookAppointmentRequest(
    val vehicleId: String,
    val date: String,
    val time: String,
    val note: String = "",
)

/** Staff confirm or decline a requested appointment. */
@Serializable
data class UpdateAppointmentRequest(val status: AppointmentStatus, val note: String = "")

/** Times a customer can pick, every half hour through the working day. */
val APPOINTMENT_TIMES: List<String> = (9..17).flatMap { hour ->
    val h = hour.toString().padStart(2, '0')
    if (hour == 17) listOf("$h:00") else listOf("$h:00", "$h:30")
}

/** How far ahead an appointment can be booked. */
const val APPOINTMENT_MAX_DAYS_AHEAD = 90

/** "10:30" → "10:30 AM", "14:00" → "2:00 PM". */
fun formatAppointmentTime(time: String): String {
    val hour = time.substringBefore(':').toIntOrNull() ?: return time
    val minute = time.substringAfter(':', "00")
    val h12 = when {
        hour == 0 -> 12
        hour > 12 -> hour - 12
        else -> hour
    }
    return "$h12:$minute ${if (hour < 12) "AM" else "PM"}"
}

/** Days since 1970-01-01 for "yyyy-MM-dd", or null if it isn't a real date. */
fun epochDayOf(date: String): Long? {
    val parts = date.split('-')
    if (parts.size != 3 || parts[0].length != 4 || parts[1].length != 2 || parts[2].length != 2) return null
    val y = parts[0].toIntOrNull() ?: return null
    val m = parts[1].toIntOrNull() ?: return null
    val d = parts[2].toIntOrNull() ?: return null
    if (m !in 1..12 || d !in 1..daysInMonth(y, m)) return null
    // Howard Hinnant's days_from_civil.
    val yy = if (m <= 2) y - 1 else y
    val era = (if (yy >= 0) yy else yy - 399) / 400
    val yoe = yy - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146097L + doe - 719468
}

/** "yyyy-MM-dd" for days since 1970-01-01. */
fun dateOfEpochDay(epochDay: Long): String {
    val z = epochDay + 719468
    val era = (if (z >= 0) z else z - 146096) / 146097
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp = (5 * doy + 2) / 153
    val d = doy - (153 * mp + 2) / 5 + 1
    val m = if (mp < 10) mp + 3 else mp - 9
    val y = yoe + era * 400 + (if (m <= 2) 1 else 0)
    return "${y.toString().padStart(4, '0')}-${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}"
}

/** "2026-12-10" → "Thu, 10 Dec 2026". */
fun formatAppointmentDate(date: String): String {
    val day = epochDayOf(date) ?: return date
    // 1970-01-01 was a Thursday.
    val weekday = listOf("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")[day.mod(7)]
    val (y, m, d) = date.split('-')
    val month = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")[m.toInt() - 1]
    return "$weekday, ${d.toInt()} $month $y"
}

private fun daysInMonth(year: Int, month: Int): Int = when (month) {
    2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}
