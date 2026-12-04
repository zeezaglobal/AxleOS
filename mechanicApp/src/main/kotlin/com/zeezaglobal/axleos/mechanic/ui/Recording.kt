package com.zeezaglobal.axleos.mechanic.ui

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import android.provider.MediaStore
import androidx.activity.result.contract.ActivityResultContract
import androidx.annotation.OptIn
import androidx.core.content.FileProvider
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.zeezaglobal.axleos.mechanic.data.VideoSource
import io.ktor.utils.io.jvm.javaio.toByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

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
    private const val TAG = "Recordings"

    /** The short side of what we upload: 720p, whichever way the phone was held. */
    private const val SHORT_SIDE = 720

    /** About 20 MB a minute: clear enough to show a fault, small enough for mobile data. */
    private const val VIDEO_BITRATE = 2_500_000

    private fun dir(context: Context) = File(context.cacheDir, "recordings").also { it.mkdirs() }

    /** A new file for the camera app to record into. */
    fun newFile(context: Context): File = File(dir(context), "${UUID.randomUUID()}.mp4")

    fun uriFor(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** What the camera produced: our file if it wrote there, otherwise the video it handed back. */
    fun input(context: Context, file: File, fallback: Uri?): Uri? {
        if (file.length() > 0) return Uri.fromFile(file)
        val uri = fallback ?: return null
        val size = context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: return null
        return uri.takeIf { size > 0 }
    }

    /**
     * The video to upload: [input] shrunk to 720p H.264 in [output], or the original when it is
     * already that small or compressing fails (the mechanic's recording is never lost).
     */
    suspend fun compressed(context: Context, input: Uri, output: File, progress: (Float) -> Unit): VideoSource {
        val size = displaySize(context, input)
        if (size != null && minOf(size.first, size.second) > SHORT_SIDE) {
            try {
                transcode(context, input, output, size, progress)
                if (output.length() > 0) return source(context, Uri.fromFile(output))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't compress the video; uploading the original", e)
            }
        }
        return source(context, input)
    }

    private fun source(context: Context, uri: Uri): VideoSource {
        if (uri.scheme == "file") {
            val file = File(uri.path!!)
            return VideoSource(file.length(), "video/mp4") { file.inputStream().toByteReadChannel() }
        }
        val resolver = context.contentResolver
        val length = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: 0L
        val type = resolver.getType(uri)?.takeIf { it.startsWith("video/") } ?: "video/mp4"
        return VideoSource(length, type) { resolver.openInputStream(uri)!!.toByteReadChannel() }
    }

    /** Width and height as the video is shown (rotation applied), or null if unreadable. */
    private fun displaySize(context: Context, uri: Uri): Pair<Int, Int>? = try {
        MediaMetadataRetriever().run {
            try {
                setDataSource(context, uri)
                val w = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return@run null
                val h = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return@run null
                val rotation = extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
                if (rotation % 180 == 0) w to h else h to w
            } finally {
                release()
            }
        }
    } catch (e: Exception) {
        Log.w(TAG, "Couldn't read the video's size", e)
        null
    }

    /** Re-encodes on the main thread's looper (Transformer needs one), polling progress. */
    @OptIn(UnstableApi::class)
    private suspend fun transcode(context: Context, input: Uri, output: File, size: Pair<Int, Int>, progress: (Float) -> Unit) =
        withContext(Dispatchers.Main) {
            val (w, h) = size
            val scale = SHORT_SIDE.toFloat() / minOf(w, h)
            val outW = even(w * scale)
            val outH = even(h * scale)
            output.delete()
            val done = CompletableDeferred<Unit>()
            val transformer = Transformer.Builder(context)
                .setVideoMimeType(MimeTypes.VIDEO_H264)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(
                    DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(VIDEO_BITRATE).build())
                        .build(),
                )
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                        done.complete(Unit)
                    }

                    override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                        done.completeExceptionally(exportException)
                    }
                })
                .build()
            val item = EditedMediaItem.Builder(MediaItem.fromUri(input))
                .setEffects(Effects(emptyList(), listOf(Presentation.createForWidthAndHeight(outW, outH, Presentation.LAYOUT_SCALE_TO_FIT))))
                .build()
            transformer.start(item, output.absolutePath)
            val holder = ProgressHolder()
            val poll = launch {
                while (isActive) {
                    if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress(holder.progress / 100f)
                    delay(250)
                }
            }
            try {
                done.await()
                progress(1f)
            } finally {
                poll.cancel()
                // Stops the export if the upload was cancelled; does nothing once it has finished.
                transformer.cancel()
            }
        }

    private fun even(value: Float): Int = (value.roundToInt() / 2 * 2).coerceAtLeast(2)

    fun delete(file: File) {
        file.delete()
    }
}
