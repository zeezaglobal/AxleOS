package com.zeezaglobal.axleos.jobs

import com.zeezaglobal.axleos.plugins.BadRequest
import com.zeezaglobal.axleos.plugins.PayloadTooLarge
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readAvailable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Keeps mechanics' videos on the server's disk, one folder per job. Swap this for object
 * storage (S3, Cloud Storage) when the server runs on more than one machine.
 */
class VideoStore(dir: String, private val maxBytes: Long) {
    private val root = File(dir).absoluteFile.also { it.mkdirs() }

    /** Streams an upload to disk without holding it in memory. Returns the file name and size. */
    suspend fun save(jobId: String, videoId: String, contentType: String, body: ByteReadChannel): Pair<String, Long> {
        val extension = EXTENSIONS[contentType.substringBefore(';').trim().lowercase()]
            ?: throw BadRequest("Upload a video (MP4, MOV, WebM or 3GP)")
        val fileName = "$jobId/$videoId.$extension"
        val file = File(root, fileName).also { it.parentFile.mkdirs() }
        var size = 0L
        try {
            withContext(Dispatchers.IO) {
                file.outputStream().buffered().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = body.readAvailable(buffer, 0, buffer.size)
                        if (read == -1) break
                        size += read
                        if (size > maxBytes) throw PayloadTooLarge("Videos can be at most ${maxBytes / (1024 * 1024)} MB. Record a shorter one.")
                        out.write(buffer, 0, read)
                    }
                }
            }
            if (size == 0L) throw BadRequest("The video is empty")
        } catch (e: Throwable) {
            file.delete()
            throw e
        }
        return fileName to size
    }

    /** The stored file, or null if it's gone. */
    fun file(fileName: String): File? = File(root, fileName).takeIf { it.isFile && it.canonicalPath.startsWith(root.canonicalPath) }

    /** Deletes the stored file. True when nothing remains — including when the file was already gone. */
    fun delete(fileName: String): Boolean {
        val file = File(root, fileName)
        if (!file.canonicalPath.startsWith(root.canonicalPath)) return false
        return !file.exists() || file.delete()
    }

    private companion object {
        val EXTENSIONS = mapOf(
            "video/mp4" to "mp4",
            "video/quicktime" to "mov",
            "video/webm" to "webm",
            "video/3gpp" to "3gp",
        )
    }
}
