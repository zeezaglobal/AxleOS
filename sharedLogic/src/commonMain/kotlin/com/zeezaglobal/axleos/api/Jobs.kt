package com.zeezaglobal.axleos.api

import kotlinx.serialization.Serializable
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days

/*
 * Service jobs: one visit of one vehicle, worked by one mechanic.
 *
 * 1. Front desk or a manager assigns a mechanic to the vehicle.
 * 2. The mechanic records a video introducing themself and sends it: the customer gets a link.
 * 3. The mechanic inspects the car, records a video of the problem and sends a quote with it.
 * 4. The customer accepts the quote, or asks for changes (and the mechanic sends a new quote).
 * 5. The mechanic records a video of the finished work and marks the job done.
 */

@Serializable
enum class JobStage(val displayName: String) {
    ASSIGNED("Mechanic assigned"),
    INTRODUCED("Mechanic introduced"),
    QUOTE_SENT("Quote sent"),
    CHANGES_REQUESTED("Changes requested"),
    QUOTE_ACCEPTED("Quote accepted"),
    COMPLETED("Work done"),
}

@Serializable
enum class VideoKind(val displayName: String) {
    INTRO("Introduction"),
    INSPECTION("Inspection"),
    FINAL("Finished work"),
}

@Serializable
enum class QuoteStatus { PENDING, CHANGES_REQUESTED, ACCEPTED, SUPERSEDED }

/** One line of a quote. [amount] is in paise (1/100 rupee), so ₹1,250.50 is 125050. */
@Serializable
data class QuoteItem(val description: String, val amount: Long)

@Serializable
data class QuoteDto(
    val id: String,
    /** 1 for the first quote, 2 after the customer asked for changes, ... */
    val version: Int,
    val items: List<QuoteItem>,
    val note: String = "",
    /** Sum of the items, in paise. */
    val total: Long,
    val currency: String = "INR",
    val status: QuoteStatus,
    /** What the customer asked to change. */
    val customerComment: String = "",
    val createdAt: Long,
    val respondedAt: Long? = null,
)

@Serializable
data class JobVideoDto(
    val id: String,
    val kind: VideoKind,
    /** Path on the server, e.g. "/public/jobs/{link}/videos/{id}"; prefix the server address. */
    val url: String,
    val sizeBytes: Long,
    val createdAt: Long,
    /** False until the mechanic sends it to the customer. */
    val sent: Boolean,
)

/** A job as staff and the mechanic see it. */
@Serializable
data class JobDto(
    val id: String,
    val branchId: String,
    val workshopName: String,
    val vehicleId: String,
    val registrationNumber: String,
    val vehicleName: String,
    val customerName: String,
    val customerPhone: String,
    val mechanicId: String,
    val mechanicName: String,
    val stage: JobStage,
    /** The page the customer gets by SMS and push. Anyone with it can watch the videos. */
    val customerLink: String,
    val videos: List<JobVideoDto>,
    /** Newest first. */
    val quotes: List<QuoteDto>,
    val createdAt: Long,
    val updatedAt: Long,
)

/** A job as the customer sees it, in the app or on the link page. Only videos already sent. */
@Serializable
data class CustomerJobView(
    val id: String,
    val vehicleId: String,
    val workshopName: String,
    val registrationNumber: String,
    val vehicleName: String,
    val mechanicName: String,
    val stage: JobStage,
    val videos: List<JobVideoDto>,
    /** The current quote, if one was sent. */
    val quote: QuoteDto? = null,
    /** The customer's number, masked, e.g. "•••• 2345". */
    val maskedPhone: String = "",
    /**
     * The customer's email, masked, e.g. "an•••@gmail.com". Empty if the workshop has none.
     * The link page's code goes here when set, otherwise to the phone (WhatsApp or SMS).
     */
    val maskedEmail: String = "",
    val createdAt: Long,
    val updatedAt: Long,
)

/** A mechanic who can be put on a job (for people who assign but can't list the team). */
@Serializable
data class MechanicOption(val id: String, val name: String, val branchIds: List<String>)

/** Assigns [mechanicId] to the vehicle's open job, or opens a new job. */
@Serializable
data class AssignJobRequest(val vehicleId: String, val mechanicId: String)

@Serializable
data class SendQuoteRequest(val items: List<QuoteItem>, val note: String = "")

/** The customer's answer to the current quote. [comment] is required when not accepting. */
@Serializable
data class QuoteResponseRequest(val accept: Boolean, val comment: String = "")

/** Answering from the link page: the SMS code proves it's the customer. */
@Serializable
data class LinkQuoteResponseRequest(val code: String, val accept: Boolean, val comment: String = "")

/** A video is gone a week after it was uploaded — the server deletes it, and the apps hide it. */
val VIDEO_RETENTION = 7.days

/** True once [createdAtMillis] is at least [VIDEO_RETENTION] before [nowMillis]. */
fun isVideoExpired(createdAtMillis: Long, nowMillis: Long): Boolean =
    nowMillis - createdAtMillis >= VIDEO_RETENTION.inWholeMilliseconds

/** Same check against the current time. */
fun isVideoExpired(createdAtMillis: Long): Boolean =
    isVideoExpired(createdAtMillis, Clock.System.now().toEpochMilliseconds())

/** Formats paise as rupees, e.g. 125050 -> "₹1,250.50", 50000 -> "₹500". */
fun formatRupees(paise: Long): String {
    val rupees = paise / 100
    val rest = paise % 100
    val grouped = rupees.toString().let { digits ->
        // Indian grouping: last three digits, then pairs (1,23,45,678).
        if (digits.length <= 3) digits
        else digits.dropLast(3).reversed().chunked(2).joinToString(",").reversed() + "," + digits.takeLast(3)
    }
    return "₹" + grouped + if (rest == 0L) "" else "." + rest.toString().padStart(2, '0')
}
