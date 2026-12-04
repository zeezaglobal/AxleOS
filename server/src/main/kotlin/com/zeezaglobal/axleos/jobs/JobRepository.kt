package com.zeezaglobal.axleos.jobs

import com.zeezaglobal.axleos.AppJson
import com.zeezaglobal.axleos.api.JobStage
import com.zeezaglobal.axleos.api.QuoteDto
import com.zeezaglobal.axleos.api.QuoteItem
import com.zeezaglobal.axleos.api.QuoteStatus
import com.zeezaglobal.axleos.api.VideoKind
import com.zeezaglobal.axleos.api.isVideoExpired
import com.zeezaglobal.axleos.db.JobVideos
import com.zeezaglobal.axleos.db.Jobs
import com.zeezaglobal.axleos.db.Quotes
import kotlinx.serialization.builtins.ListSerializer
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNull
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.util.UUID

data class JobRecord(
    val id: String,
    val branchId: String,
    val vehicleId: String,
    val mechanicId: String,
    val stage: JobStage,
    val linkToken: String,
    val createdAt: Long,
    val updatedAt: Long,
)

data class VideoRecord(
    val id: String,
    val jobId: String,
    val kind: VideoKind,
    val fileName: String,
    val sizeBytes: Long,
    val createdAt: Long,
    val sentAt: Long?,
)

/** Every function must be called inside a database transaction (see AppDatabase.query). */
class JobRepository {
    private val itemsSerializer = ListSerializer(QuoteItem.serializer())

    fun findById(id: String): JobRecord? = list(Jobs.id eq id).singleOrNull()

    fun findByLinkToken(token: String): JobRecord? = list(Jobs.linkToken eq token).singleOrNull()

    /** The vehicle's job that isn't finished yet, if any. */
    fun findOpenForVehicle(vehicleId: String): JobRecord? =
        list((Jobs.vehicleId eq vehicleId) and (Jobs.stage neq JobStage.COMPLETED.name)).firstOrNull()

    fun listAll(): List<JobRecord> = list(null)

    fun listInBranches(branchIds: Set<String>): List<JobRecord> =
        if (branchIds.isEmpty()) emptyList() else list(Jobs.branchId inList branchIds)

    fun listForMechanic(mechanicId: String): List<JobRecord> = list(Jobs.mechanicId eq mechanicId)

    fun listForVehicles(vehicleIds: Collection<String>): List<JobRecord> =
        if (vehicleIds.isEmpty()) emptyList() else list(Jobs.vehicleId inList vehicleIds)

    fun create(branchId: String, vehicleId: String, mechanicId: String, linkToken: String): JobRecord {
        val id = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        Jobs.insert {
            it[Jobs.id] = id
            it[Jobs.branchId] = branchId
            it[Jobs.vehicleId] = vehicleId
            it[Jobs.mechanicId] = mechanicId
            it[Jobs.stage] = JobStage.ASSIGNED.name
            it[Jobs.linkToken] = linkToken
            it[Jobs.createdAt] = now
            it[Jobs.updatedAt] = now
        }
        return findById(id)!!
    }

    fun setMechanic(id: String, mechanicId: String) = touch(id) { it[Jobs.mechanicId] = mechanicId }

    fun setStage(id: String, stage: JobStage) = touch(id) { it[Jobs.stage] = stage.name }

    // ---- Videos ----

    /** Live videos only: expired ones are hidden everywhere, even before the cleanup pass deletes them. */
    fun videos(jobId: String): List<VideoRecord> {
        val now = System.currentTimeMillis()
        return JobVideos.selectAll().where { JobVideos.jobId eq jobId }.map(::toVideo)
            .filter { !isVideoExpired(it.createdAt, now) }.sortedBy { it.createdAt }
    }

    /** Null when the video doesn't exist — or when it's expired. */
    fun findVideo(jobId: String, videoId: String): VideoRecord? =
        JobVideos.selectAll().where { (JobVideos.jobId eq jobId) and (JobVideos.id eq videoId) }.map(::toVideo).singleOrNull()
            ?.takeUnless { isVideoExpired(it.createdAt, System.currentTimeMillis()) }

    /** Videos uploaded before [cutoff] (epoch ms), for the cleanup pass. */
    fun expiredVideos(cutoff: Long): List<VideoRecord> =
        JobVideos.selectAll().where { JobVideos.createdAt less cutoff }.map(::toVideo)

    /** Removes one video row (the cleanup pass deletes the file first). */
    fun deleteVideo(videoId: String) {
        JobVideos.deleteWhere { JobVideos.id eq videoId }
    }

    fun addVideo(jobId: String, videoId: String, kind: VideoKind, fileName: String, sizeBytes: Long): VideoRecord {
        JobVideos.insert {
            it[JobVideos.id] = videoId
            it[JobVideos.jobId] = jobId
            it[JobVideos.kind] = kind.name
            it[JobVideos.fileName] = fileName
            it[JobVideos.sizeBytes] = sizeBytes
            it[JobVideos.createdAt] = System.currentTimeMillis()
        }
        touch(jobId) { }
        return findVideo(jobId, videoId)!!
    }

    /** Marks the job's draft videos of [kind] as sent to the customer. */
    fun markVideosSent(jobId: String, kind: VideoKind) {
        JobVideos.update({ (JobVideos.jobId eq jobId) and (JobVideos.kind eq kind.name) and JobVideos.sentAt.isNull() }) {
            it[JobVideos.sentAt] = System.currentTimeMillis()
        }
    }

    // ---- Quotes ----

    /** Newest first. */
    fun quotes(jobId: String): List<QuoteDto> =
        Quotes.selectAll().where { Quotes.jobId eq jobId }.map(::toQuote).sortedByDescending { it.version }

    fun addQuote(jobId: String, version: Int, items: List<QuoteItem>, note: String): QuoteDto {
        val id = UUID.randomUUID().toString()
        Quotes.insert {
            it[Quotes.id] = id
            it[Quotes.jobId] = jobId
            it[Quotes.version] = version
            it[Quotes.items] = AppJson.encodeToString(itemsSerializer, items)
            it[Quotes.note] = note
            it[Quotes.total] = items.sumOf(QuoteItem::amount)
            it[Quotes.status] = QuoteStatus.PENDING.name
            it[Quotes.createdAt] = System.currentTimeMillis()
        }
        return quotes(jobId).first { it.id == id }
    }

    fun setQuoteStatus(quoteId: String, status: QuoteStatus, customerComment: String? = null) {
        Quotes.update({ Quotes.id eq quoteId }) {
            it[Quotes.status] = status.name
            if (customerComment != null) {
                it[Quotes.customerComment] = customerComment
                it[Quotes.respondedAt] = System.currentTimeMillis()
            }
        }
    }

    private fun touch(id: String, change: (org.jetbrains.exposed.v1.core.statements.UpdateStatement) -> Unit) {
        Jobs.update({ Jobs.id eq id }) {
            change(it)
            it[Jobs.updatedAt] = System.currentTimeMillis()
        }
    }

    /** Most recently changed first. */
    private fun list(where: Op<Boolean>?): List<JobRecord> {
        val query = Jobs.selectAll()
        where?.let { query.where { it } }
        return query.map(::toRecord).sortedByDescending { it.updatedAt }
    }

    private fun toRecord(row: ResultRow) = JobRecord(
        id = row[Jobs.id],
        branchId = row[Jobs.branchId],
        vehicleId = row[Jobs.vehicleId],
        mechanicId = row[Jobs.mechanicId],
        stage = JobStage.valueOf(row[Jobs.stage]),
        linkToken = row[Jobs.linkToken],
        createdAt = row[Jobs.createdAt],
        updatedAt = row[Jobs.updatedAt],
    )

    private fun toVideo(row: ResultRow) = VideoRecord(
        id = row[JobVideos.id],
        jobId = row[JobVideos.jobId],
        kind = VideoKind.valueOf(row[JobVideos.kind]),
        fileName = row[JobVideos.fileName],
        sizeBytes = row[JobVideos.sizeBytes],
        createdAt = row[JobVideos.createdAt],
        sentAt = row[JobVideos.sentAt],
    )

    private fun toQuote(row: ResultRow) = QuoteDto(
        id = row[Quotes.id],
        version = row[Quotes.version],
        items = AppJson.decodeFromString(itemsSerializer, row[Quotes.items]),
        note = row[Quotes.note],
        total = row[Quotes.total],
        status = QuoteStatus.valueOf(row[Quotes.status]),
        customerComment = row[Quotes.customerComment],
        createdAt = row[Quotes.createdAt],
        respondedAt = row[Quotes.respondedAt],
    )
}
