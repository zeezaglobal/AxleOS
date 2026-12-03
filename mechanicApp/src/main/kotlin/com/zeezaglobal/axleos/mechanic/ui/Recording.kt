package com.zeezaglobal.axleos.mechanic.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContract
import androidx.core.content.FileProvider
import com.zeezaglobal.axleos.mechanic.data.VideoSource
import io.ktor.utils.io.jvm.javaio.toByteReadChannel
import java.io.File
import java.util.UUID

/** The phone's camera app records the video (no camera permission or recorder of our own needed). */
class RecordVideo : ActivityResultContract<Uri, RecordVideo.Result>() {
    /** [data] is set by camera apps that ignore the file we asked them to write to. */
    data class Result(val ok: Boolean, val data: Uri?)

    override fun createIntent(context: Context, input: Uri): Intent =
        Intent(MediaStore.ACTION_VIDEO_CAPTURE)
            .putExtra(MediaStore.EXTRA_OUTPUT, input)
            .putExtra(MediaStore.EXTRA_DURATION_LIMIT, MAX_SECONDS)
            .putExtra(MediaStore.EXTRA_VIDEO_QUALITY, 1)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)

    override fun parseResult(resultCode: Int, intent: Intent?) = Result(resultCode == Activity.RESULT_OK, intent?.data)

    companion object {
        /** Long enough to explain a problem, short enough to upload on mobile data. */
        const val MAX_SECONDS = 120
    }
}

object Recordings {
    private fun dir(context: Context) = File(context.cacheDir, "recordings").also { it.mkdirs() }

    /** A new file for the camera app to record into. */
    fun newFile(context: Context): File = File(dir(context), "${UUID.randomUUID()}.mp4")

    fun uriFor(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** What the camera produced: our file if it wrote there, otherwise the video it handed back. */
    fun source(context: Context, file: File, fallback: Uri?): VideoSource? {
        if (file.length() > 0) {
            return VideoSource(file.length(), "video/mp4") { file.inputStream().toByteReadChannel() }
        }
        val uri = fallback ?: return null
        val resolver = context.contentResolver
        val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: return null
        if (size <= 0) return null
        val type = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        return VideoSource(size, type) { resolver.openInputStream(uri)!!.toByteReadChannel() }
    }

    fun delete(file: File) {
        file.delete()
    }
}
