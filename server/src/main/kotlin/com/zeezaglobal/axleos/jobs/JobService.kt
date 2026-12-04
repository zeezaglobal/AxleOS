package com.zeezaglobal.axleos.jobs

import com.zeezaglobal.axleos.api.AssignJobRequest
import com.zeezaglobal.axleos.api.CustomerJobView
import com.zeezaglobal.axleos.api.JobDto
import com.zeezaglobal.axleos.api.JobStage
import com.zeezaglobal.axleos.api.JobVideoDto
import com.zeezaglobal.axleos.api.LinkQuoteResponseRequest
import com.zeezaglobal.axleos.api.MechanicOption
import com.zeezaglobal.axleos.api.NotificationKind
import com.zeezaglobal.axleos.api.QuoteItem
import com.zeezaglobal.axleos.api.QuoteResponseRequest
import com.zeezaglobal.axleos.api.QuoteStatus
import com.zeezaglobal.axleos.api.SendQuoteRequest
import com.zeezaglobal.axleos.api.VehicleDto
import com.zeezaglobal.axleos.api.VehicleStatus
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.api.formatRupees
import com.zeezaglobal.axleos.auth.Permission
import com.zeezaglobal.axleos.auth.CustomerPrincipal
import com.zeezaglobal.axleos.auth.Role
import com.zeezaglobal.axleos.auth.UserPrincipal
import com.zeezaglobal.axleos.auth.canAccessBranch
import com.zeezaglobal.axleos.auth.require
import com.zeezaglobal.axleos.auth.requireBranchAccess
import com.zeezaglobal.axleos.branches.BranchRepository
import com.zeezaglobal.axleos.customerapp.CustomerAppService
import com.zeezaglobal.axleos.customerapp.EmailSender
import com.zeezaglobal.axleos.customerapp.SmsMessage
import com.zeezaglobal.axleos.customerapp.SmsSender
import com.zeezaglobal.axleos.customers.CustomerRepository
import com.zeezaglobal.axleos.db.AppDatabase
import com.zeezaglobal.axleos.notifications.NotificationService
import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.Conflict
import com.zeezaglobal.axleos.plugins.NotFound
import com.zeezaglobal.axleos.plugins.Unauthorized
import com.zeezaglobal.axleos.users.UserRepository
import com.zeezaglobal.axleos.vehicles.VehicleRepository
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID

/**
 * Service jobs (see api/Jobs.kt): staff assign a mechanic, the mechanic sends videos and a quote,
 * the customer answers. Each step the customer should know about goes to them by push and inbox, and
 * by email when the workshop has their email, otherwise by WhatsApp/SMS.
 */
class JobService(
    private val db: AppDatabase,
    private val jobs: JobRepository,
    private val vehicles: VehicleRepository,
    private val customers: CustomerRepository,
    private val users: UserRepository,
    private val branches: BranchRepository,
    private val videos: VideoStore,
    private val notifications: NotificationService,
    private val customerApp: CustomerAppService,
    private val email: EmailSender,
    private val sms: SmsSender,
    private val publicWebUrl: String,
) {
    private val log = LoggerFactory.getLogger(JobService::class.java)
    private val random = SecureRandom()

    // ---- Staff ----

    /** Jobs in one branch or every branch the caller can see, most recently changed first. */
    suspend fun list(actor: UserPrincipal, branchId: String?): List<JobDto> {
        actor.require(Permission.VEHICLE_READ)
        branchId?.let(actor::requireBranchAccess)
        return db.query {
            val records = when {
                branchId != null -> jobs.listInBranches(setOf(branchId))
                actor.role.isGlobal -> jobs.listAll()
                else -> jobs.listInBranches(actor.branchIds)
            }
            records.map(::toDto)
        }
    }

    /** Active mechanics the caller can assign, in one branch or all of theirs. */
    suspend fun mechanics(actor: UserPrincipal, branchId: String?): List<MechanicOption> {
        actor.require(Permission.JOB_ASSIGN)
        branchId?.let(actor::requireBranchAccess)
        return db.query {
            when {
                branchId != null -> users.listInBranches(setOf(branchId))
                actor.role.isGlobal -> users.listAll()
                else -> users.listInBranches(actor.branchIds)
            }.filter { it.role == Role.MECHANIC && it.active }
                .sortedBy { it.name }
                .map { MechanicOption(it.id, it.name, it.branchIds.toList()) }
        }
    }

    /** Puts a mechanic on the vehicle's open job, or opens a new job if the last one is done. */
    suspend fun assign(actor: UserPrincipal, request: AssignJobRequest): JobDto {
        actor.require(Permission.JOB_ASSIGN)
        val (job, reassigned) = db.query {
            val vehicle = vehicles.findById(request.vehicleId)
            if (vehicle == null || !actor.canAccessBranch(vehicle.branchId)) throw NotFound("Vehicle not found")
            val mechanic = users.findById(request.mechanicId)
            if (mechanic == null || vehicle.branchId !in mechanic.branchIds) {
                throw BadRequest("Pick a mechanic from this vehicle's branch")
            }
            if (mechanic.role != Role.MECHANIC) throw BadRequest("${mechanic.name} isn't a mechanic")
            if (!mechanic.active) throw BadRequest("${mechanic.name}'s account is deactivated")

            val open = jobs.findOpenForVehicle(vehicle.id)
            when {
                open == null -> jobs.create(vehicle.branchId, vehicle.id, mechanic.id, newLinkToken()) to true
                open.mechanicId == mechanic.id -> open to false
                else -> {
                    jobs.setMechanic(open.id, mechanic.id)
                    jobs.findById(open.id)!! to true
                }
            }.let { (record, changed) -> toDto(record) to changed }
        }
        if (reassigned) {
            notifications.notifyStaff(
                job.mechanicId,
                title = "New job: ${job.registrationNumber}",
                body = "${job.vehicleName} · ${job.customerName}. Record a short video introducing yourself.",
                data = mapOf("jobId" to job.id),
            )
        }
        return job
    }

    // ---- Mechanic ----

    /** The caller's jobs: unfinished first, then most recently changed. */
    suspend fun mechanicJobs(actor: UserPrincipal): List<JobDto> {
        actor.require(Permission.JOB_WORK)
        return db.query {
            jobs.listForMechanic(actor.id)
                .sortedWith(compareBy<JobRecord> { it.stage == JobStage.COMPLETED }.thenByDescending { it.updatedAt })
                .map(::toDto)
        }
    }

    suspend fun mechanicJob(actor: UserPrincipal, id: String): JobDto = db.query { toDto(ownJob(actor, id)) }

    /** Stores a video the mechanic recorded. It reaches the customer with the next step they send. */
    suspend fun uploadVideo(actor: UserPrincipal, id: String, kind: VideoKind, contentType: String, body: ByteReadChannel): JobVideoDto {
        val job = db.query { ownJob(actor, id) }
        val allowed = when (kind) {
            VideoKind.INTRO -> setOf(JobStage.ASSIGNED, JobStage.INTRODUCED)
            VideoKind.INSPECTION -> setOf(JobStage.INTRODUCED, JobStage.QUOTE_SENT, JobStage.CHANGES_REQUESTED)
            VideoKind.FINAL -> setOf(JobStage.QUOTE_ACCEPTED)
        }
        if (job.stage !in allowed) throw Conflict("An ${kind.displayName.lowercase()} video can't be added now (${job.stage.displayName})")
        val videoId = UUID.randomUUID().toString()
        val (fileName, size) = videos.save(job.id, videoId, contentType, body)
        return db.query { toVideoDto(job, jobs.addVideo(job.id, videoId, kind, fileName, size)) }
    }

    /** Sends the introduction video: the customer gets the job's link by SMS and push. */
    suspend fun introduce(actor: UserPrincipal, id: String): JobDto {
        val job = db.query {
            val job = ownJob(actor, id)
            if (job.stage != JobStage.ASSIGNED && job.stage != JobStage.INTRODUCED) throw Conflict("The introduction was already sent")
            if (jobs.videos(job.id).none { it.kind == VideoKind.INTRO }) throw Conflict("Record your introduction video first")
            jobs.markVideosSent(job.id, VideoKind.INTRO)
            jobs.setStage(job.id, JobStage.INTRODUCED)
            toDto(jobs.findById(job.id)!!)
        }
        tellCustomer(
            job,
            title = "Meet ${job.mechanicName}, your mechanic",
            body = "${job.mechanicName} from ${job.workshopName} is looking after your ${job.vehicleName} (${job.registrationNumber}). " +
                "Watch their introduction: ${job.customerLink}",
        )
        return job
    }

    /** Sends the quote with the inspection videos. A new quote replaces one still waiting for an answer. */
    suspend fun sendQuote(actor: UserPrincipal, id: String, request: SendQuoteRequest): JobDto {
        val items = request.items.map { QuoteItem(it.description.trim(), it.amount) }
        val note = request.note.trim()
        if (items.isEmpty()) throw BadRequest("Add at least one item to the quote")
        if (items.size > 30) throw BadRequest("A quote can have at most 30 items")
        items.forEach {
            if (it.description.isEmpty() || it.description.length > 120) throw BadRequest("Each item needs a description of up to 120 characters")
            if (it.amount !in 0..MAX_AMOUNT) throw BadRequest("Each amount must be between ₹0 and ${formatRupees(MAX_AMOUNT)}")
        }
        if (note.length > 500) throw BadRequest("The note can be at most 500 characters")

        val (job, quote) = db.query {
            val job = ownJob(actor, id)
            if (job.stage !in setOf(JobStage.INTRODUCED, JobStage.QUOTE_SENT, JobStage.CHANGES_REQUESTED)) {
                throw Conflict(
                    if (job.stage == JobStage.ASSIGNED) "Send your introduction first" else "The quote can't change now (${job.stage.displayName})",
                )
            }
            if (jobs.videos(job.id).none { it.kind == VideoKind.INSPECTION }) throw Conflict("Record a video of what you found first")
            val previous = jobs.quotes(job.id)
            // A quote still waiting for an answer is replaced; answered ones keep the customer's reply as history.
            previous.filter { it.status == QuoteStatus.PENDING }.forEach { jobs.setQuoteStatus(it.id, QuoteStatus.SUPERSEDED) }
            val quote = jobs.addQuote(job.id, (previous.maxOfOrNull { it.version } ?: 0) + 1, items, note)
            jobs.markVideosSent(job.id, VideoKind.INSPECTION)
            jobs.setStage(job.id, JobStage.QUOTE_SENT)
            vehicles.updateStatus(job.vehicleId, VehicleStatus.INSPECTION, QUOTE_SENT_NOTE)
            toDto(jobs.findById(job.id)!!) to quote
        }
        tellCustomer(
            job,
            title = "${if (quote.version > 1) "Updated quote" else "Quote"} for ${job.registrationNumber}: ${formatRupees(quote.total)}",
            body = "${job.mechanicName} inspected your ${job.vehicleName}. Watch what they found and approve the quote: ${job.customerLink}",
        )
        return job
    }

    /** Sends the video of the finished work and closes the job. */
    suspend fun complete(actor: UserPrincipal, id: String): JobDto {
        val job = db.query {
            val job = ownJob(actor, id)
            if (job.stage != JobStage.QUOTE_ACCEPTED) throw Conflict("The customer has to accept the quote first")
            if (jobs.videos(job.id).none { it.kind == VideoKind.FINAL }) throw Conflict("Record a video of the finished work first")
            jobs.markVideosSent(job.id, VideoKind.FINAL)
            jobs.setStage(job.id, JobStage.COMPLETED)
            vehicles.updateStatus(job.vehicleId, VehicleStatus.READY, "")
            toDto(jobs.findById(job.id)!!)
        }
        tellCustomer(
            job,
            title = "${job.registrationNumber} is fixed",
            body = "Your ${job.vehicleName} is ready for pickup. Watch ${job.mechanicName}'s video of the finished work: ${job.customerLink}",
        )
        return job
    }

    // ---- Customer (app) ----

    /** Jobs on every vehicle recorded under the phone number or email the customer signed in with, newest first. */
    suspend fun customerJobs(customer: CustomerPrincipal): List<CustomerJobView> = db.query {
        val customerIds = customers.listForCustomerKey(customer.key).map { it.id }
        val vehicleIds = vehicles.listForCustomers(customerIds).map { it.id }
        jobs.listForVehicles(vehicleIds).sortedByDescending { it.createdAt }.map(::toCustomerView)
    }

    suspend fun respondAsCustomer(customer: CustomerPrincipal, jobId: String, request: QuoteResponseRequest): CustomerJobView {
        val job = db.query {
            val job = jobs.findById(jobId)
            if (job == null || !belongsTo(vehicleOf(job), customer)) throw NotFound("Job not found")
            job
        }
        return respond(job, request.accept, request.comment)
    }

    // ---- Customer (link page, no sign-in) ----

    suspend fun linkView(token: String): CustomerJobView = db.query { toCustomerView(byLink(token)) }

    /**
     * Sends the customer a code, to confirm it's them before they answer a quote: by email when the
     * workshop has it, otherwise by WhatsApp/SMS to their number.
     */
    suspend fun linkRequestCode(token: String) {
        val address = db.query { codeAddress(vehicleOf(byLink(token))) }
        customerApp.sendQuoteCode(address)
    }

    suspend fun linkRespond(token: String, request: LinkQuoteResponseRequest): CustomerJobView {
        val (job, address) = db.query { byLink(token).let { it to codeAddress(vehicleOf(it)) } }
        if (!customerApp.useQuoteCode(address, request.code)) throw Unauthorized("That code is wrong or has expired")
        return respond(job, request.accept, request.comment)
    }

    /** A video file for the link page and the apps. Anyone with the link can watch. */
    suspend fun videoFile(token: String, videoId: String): File {
        val video = db.query { jobs.findVideo(byLink(token).id, videoId) } ?: throw NotFound("Video not found")
        return videos.file(video.fileName) ?: throw NotFound("Video not found")
    }

    // ---- Shared ----

    private suspend fun respond(job: JobRecord, accept: Boolean, rawComment: String): CustomerJobView {
        val comment = rawComment.trim()
        if (!accept && comment.isEmpty()) throw BadRequest("Tell the mechanic what to change")
        if (comment.length > 500) throw BadRequest("The comment can be at most 500 characters")
        val (view, staff) = db.query {
            val current = jobs.findById(job.id)!!
            val quote = jobs.quotes(job.id).firstOrNull()
            if (current.stage != JobStage.QUOTE_SENT || quote?.status != QuoteStatus.PENDING) {
                throw Conflict("There's no quote waiting for an answer")
            }
            if (accept) {
                jobs.setQuoteStatus(quote.id, QuoteStatus.ACCEPTED, comment)
                jobs.setStage(job.id, JobStage.QUOTE_ACCEPTED)
                vehicles.updateStatus(job.vehicleId, VehicleStatus.IN_SERVICE, "")
            } else {
                jobs.setQuoteStatus(quote.id, QuoteStatus.CHANGES_REQUESTED, comment)
                jobs.setStage(job.id, JobStage.CHANGES_REQUESTED)
                // The "waiting for your approval" note no longer holds.
                vehicles.updateStatus(job.vehicleId, VehicleStatus.INSPECTION, CHANGES_REQUESTED_NOTE)
            }
            val updated = jobs.findById(job.id)!!
            toCustomerView(updated) to toDto(updated)
        }
        notifications.notifyStaff(
            staff.mechanicId,
            title = if (accept) "Quote accepted: ${staff.registrationNumber}" else "Changes requested: ${staff.registrationNumber}",
            body = if (accept) "${staff.customerName} accepted ${formatRupees(view.quote!!.total)}. Go ahead with the work."
            else "${staff.customerName}: \"$comment\"",
            data = mapOf("jobId" to staff.id),
        )
        return view
    }

    /**
     * Push and inbox (wherever they signed in: by phone or email), plus the link by email, or by
     * WhatsApp/SMS when the workshop has no email. A failed message is logged: the push and inbox still work.
     */
    private suspend fun tellCustomer(job: JobDto, title: String, body: String) {
        val address = db.query { vehicles.findById(job.vehicleId)?.customerEmail.orEmpty().lowercase() }
        notifications.notify(
            listOfNotNull(job.customerPhone, address.ifBlank { null }),
            NotificationKind.SERVICE_JOB,
            title = title.take(120),
            body = body.take(1000),
            vehicleId = job.vehicleId,
            extra = mapOf("jobId" to job.id, "link" to job.customerLink),
        )
        try {
            if (address.isNotBlank()) email.send(address, "AxleOS: $title", body)
            else sms.send(job.customerPhone, SmsMessage.JobUpdate(title, body, job.customerLink))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            log.warn("Message to the customer failed for job {}", job.id, e)
        }
    }

    /** The caller's own job; anyone else's looks missing. Call inside a transaction. */
    private fun ownJob(actor: UserPrincipal, id: String): JobRecord {
        actor.require(Permission.JOB_WORK)
        val job = jobs.findById(id)
        if (job == null || job.mechanicId != actor.id) throw NotFound("Job not found")
        return job
    }

    /** Where the link page's code goes: their email if the workshop has one, else their number. */
    private fun codeAddress(vehicle: VehicleDto): String = vehicle.customerEmail.ifBlank { vehicle.customerPhone }

    private fun belongsTo(vehicle: VehicleDto, customer: CustomerPrincipal): Boolean =
        customer.key == vehicle.customerPhone || customer.key == vehicle.customerEmail.lowercase()

    private fun byLink(token: String): JobRecord = jobs.findByLinkToken(token) ?: throw NotFound("This link isn't valid")

    private fun vehicleOf(job: JobRecord): VehicleDto = vehicles.findById(job.vehicleId)!!

    private fun toDto(job: JobRecord): JobDto {
        val vehicle = vehicleOf(job)
        return JobDto(
            id = job.id,
            branchId = job.branchId,
            workshopName = branches.findById(job.branchId)?.name ?: "",
            vehicleId = vehicle.id,
            registrationNumber = vehicle.registrationNumber,
            vehicleName = "${vehicle.make} ${vehicle.model}",
            customerName = vehicle.customerName,
            customerPhone = vehicle.customerPhone,
            mechanicId = job.mechanicId,
            mechanicName = users.findById(job.mechanicId)?.name ?: "",
            stage = job.stage,
            customerLink = "$publicWebUrl/v/${job.linkToken}",
            videos = jobs.videos(job.id).map { toVideoDto(job, it) },
            quotes = jobs.quotes(job.id),
            createdAt = job.createdAt,
            updatedAt = job.updatedAt,
        )
    }

    /** Only what was sent; of the introduction and final video, only the latest take. */
    private fun toCustomerView(job: JobRecord): CustomerJobView {
        val vehicle = vehicleOf(job)
        val sent = jobs.videos(job.id).filter { it.sentAt != null }
        val shown = sent.filter { it.kind == VideoKind.INSPECTION } +
            listOfNotNull(sent.lastOrNull { it.kind == VideoKind.INTRO }, sent.lastOrNull { it.kind == VideoKind.FINAL })
        return CustomerJobView(
            id = job.id,
            vehicleId = job.vehicleId,
            workshopName = branches.findById(job.branchId)?.name ?: "",
            registrationNumber = vehicle.registrationNumber,
            vehicleName = "${vehicle.make} ${vehicle.model}",
            mechanicName = users.findById(job.mechanicId)?.name ?: "",
            stage = job.stage,
            videos = shown.sortedBy { it.createdAt }.map { toVideoDto(job, it) },
            quote = jobs.quotes(job.id).firstOrNull { it.status != QuoteStatus.SUPERSEDED },
            maskedPhone = "•••• " + vehicle.customerPhone.takeLast(4),
            maskedEmail = maskEmail(vehicle.customerEmail),
            createdAt = job.createdAt,
            updatedAt = job.updatedAt,
        )
    }

    private fun toVideoDto(job: JobRecord, video: VideoRecord) = JobVideoDto(
        id = video.id,
        kind = video.kind,
        url = "/public/jobs/${job.linkToken}/videos/${video.id}",
        sizeBytes = video.sizeBytes,
        createdAt = video.createdAt,
        sent = video.sentAt != null,
    )

    private fun newLinkToken(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(random::nextBytes))

    companion object {
        /** ₹1 crore, in paise. */
        private const val MAX_AMOUNT = 1_000_000_000L

        // The vehicle's status note while its quote is out, shown on the customer's vehicle card.
        const val QUOTE_SENT_NOTE = "Quote sent, waiting for your approval"
        const val CHANGES_REQUESTED_NOTE = "You asked for changes. Your mechanic is preparing a new quote."
    }
}

/** "anita@gmail.com" -> "an•••@gmail.com", so the link page shows where the code went without giving it away. */
internal fun maskEmail(address: String): String {
    val at = address.indexOf('@')
    if (at <= 0) return ""
    return address.take(minOf(2, at)) + "•••" + address.substring(at)
}
