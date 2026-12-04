package com.zeezaglobal.axleos.jobs

import com.zeezaglobal.axleos.api.VIDEO_RETENTION
import com.zeezaglobal.axleos.db.AppDatabase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory
import kotlin.time.Duration.Companion.hours

/**
 * Deletes videos a week after they were uploaded — the file off the disk and the
 * row out of the database, so nothing dangles. Runs on a loop in the background
 * (started in Application.module); listings also hide expired videos, so a video
 * is never playable past its week even between runs.
 */
class VideoCleanup(
    private val db: AppDatabase,
    private val jobs: JobRepository,
    private val videos: VideoStore,
) {
    private val log = LoggerFactory.getLogger(VideoCleanup::class.java)

    /** One pass: every video older than [VIDEO_RETENTION], file first, then its row. Returns how many were deleted. */
    suspend fun runOnce(nowMillis: Long = System.currentTimeMillis()): Int {
        val cutoff = nowMillis - VIDEO_RETENTION.inWholeMilliseconds
        val expired = db.query { jobs.expiredVideos(cutoff) }
        var deleted = 0
        for (video in expired) {
            try {
                if (!videos.delete(video.fileName)) {
                    log.warn("Video {}: could not delete {}, keeping the row for the next run", video.id, video.fileName)
                    continue
                }
                db.query { jobs.deleteVideo(video.id) }
                deleted++
            } catch (e: Exception) {
                log.warn("Video {}: cleanup failed, will retry on the next run", video.id, e)
            }
        }
        if (expired.isNotEmpty()) log.info("Video cleanup: deleted {} of {} expired videos", deleted, expired.size)
        return deleted
    }

    /** Loops until the server stops: one pass, then an hour's wait. */
    suspend fun runLoop() {
        while (true) {
            try {
                runOnce()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.warn("Video cleanup failed, will retry", e)
            }
            delay(INTERVAL)
        }
    }

    companion object {
        /** How often the cleanup pass runs. */
        val INTERVAL = 1.hours
    }
}
