package com.jtech.zemer.statuses

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.core.net.toUri
import com.jtech.zemer.R
import com.jtech.zemer.utils.reportException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Orchestrates saving a status to the device gallery and recording it in [StatusDownloadsStore]: fetch
 * the media bytes (image/video) or take a caller-rendered text bitmap, write it under `Zemer/Status`
 * ([StatusGallery]), then index it. Removal deletes the gallery file first, then drops the record. All
 * off the main thread; fail-soft (a failed save reports and returns a failure Result, never crashes).
 */
@Singleton
class StatusDownloadManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val store: StatusDownloadsStore,
) {
    // the shared status client: signed when the media is on a Zemer host (Zemer's own statuses)
    private val http get() = statusHttp

    val downloads: Flow<List<StatusDownload>> = store.downloads
    val savedIds: Flow<Set<String>> = store.savedIds

    /**
     * Save [post] (belonging to [creator]) to the gallery and index it. For a text status the caller
     * supplies [renderTextBitmap] (a theme-colored render), which is only invoked for `kind == "text"`.
     * Idempotent-ish: re-saving overwrites the index entry; callers gate on "already saved" first.
     */
    suspend fun save(
        post: StatusPost,
        creator: StatusCreator,
        renderTextBitmap: (() -> Bitmap)? = null,
        onProgress: (Float) -> Unit = {},
    ): Result<StatusDownload> = runCatching {
        if (!StatusGallery.canWrite(context)) throw MissingStoragePermission()
        val creatorName = creator.displayName
        val baseName = statusDownloadStamp(post.postedAt)
        val uri: Uri = when (post.kind) {
            "video" -> fetched(statusMediaUrl(post.mediaPath), onProgress) { file, mime ->
                StatusGallery.saveVideo(context, file, mime.ifBlank { "video/mp4" }, creatorName, baseName)
            }
            "image" -> fetched(statusMediaUrl(post.mediaPath), onProgress) { file, mime ->
                StatusGallery.saveImage(context, file, mime.ifBlank { "image/jpeg" }, creatorName, baseName)
            }
            "text" -> {
                val bitmap = renderTextBitmap?.invoke()
                    ?: error("text status save requires a rendered bitmap")
                StatusGallery.saveBitmap(context, bitmap, creatorName, baseName)
            }
            else -> error("unsupported status kind ${post.kind}")
        }
        StatusDownload(
            id = post.id,
            kind = post.kind,
            creatorId = creator.id,
            creatorName = creator.displayName,
            creatorAvatar = creator.avatarPath,
            postedAt = post.postedAt,
            caption = post.caption,
            textBody = post.textBody,
            mediaUri = uri.toString(),
            savedAt = System.currentTimeMillis(),
        ).also { store.add(it) }
    }.onFailure { if (isStatusSaveBug(it)) reportException(it) }

    /** Delete the saved gallery file and drop the index record. */
    suspend fun remove(download: StatusDownload) {
        runCatching {
            StatusGallery.delete(context, download.mediaUri.toUri())
        }.onFailure { reportException(it) }
        store.remove(download.id)
    }

    /**
     * Downloads [url] into a temporary cache file and hands it to [save] with its mime type. A file, not a
     * byte array: a video status can be tens of MB, more than a small heap holds (v41: 128 MB heap, a 38 MB
     * video). A failed download never reaches the gallery; the temporary file is always deleted.
     */
    private suspend fun <T> fetched(
        url: String?,
        onProgress: (Float) -> Unit,
        save: suspend (File, String) -> T,
    ): T {
        // the platform listed the status without its media: the save fails (the caller says so), not a bug
        if (url == null) throw MissingStatusMedia()
        val file = withContext(Dispatchers.IO) { File.createTempFile("status", null, context.cacheDir) }
        try {
            return save(file, download(url, file, onProgress))
        } finally {
            file.delete()
        }
    }

    /** Writes [url]'s body into [file] and returns its mime type. */
    private suspend fun download(
        url: String,
        file: File,
        onProgress: (Float) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            require(response.isSuccessful) { "status media fetch failed: HTTP ${response.code}" }
            val body = response.body ?: error("empty status media body")
            val mime = body.contentType()?.toString()?.substringBefore(';')?.trim().orEmpty()
            val total = body.contentLength() // -1 if the server didn't send Content-Length
            file.outputStream().use { out -> body.byteStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                var read = 0L
                var lastReported = 0f
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    read += n
                    if (total > 0) {
                        val fraction = (read.toFloat() / total).coerceIn(0f, 1f)
                        // Throttle to ~1% steps so a multi-MB file doesn't spam the UI callback.
                        if (fraction - lastReported >= 0.01f || fraction >= 1f) {
                            lastReported = fraction
                            onProgress(fraction)
                        }
                    }
                }
            } }
            mime
        }
    }
}

/** The status kinds [StatusDownloadManager.save] can write to the gallery; the viewer offers Save only for these. */
val SAVEABLE_STATUS_KINDS = setOf("video", "image", "text")

/** A status whose media path the platform did not send: nothing to save, and nothing to report. */
internal class MissingStatusMedia : Exception("status media url was null")

/** The user did not grant the storage permission a save needs before Android 10: the viewer says so. */
internal class MissingStoragePermission : Exception("storage permission not granted")

/** Whether a failed save is worth a report, not a state the user or the platform left it in. */
internal fun isStatusSaveBug(failure: Throwable): Boolean =
    failure !is MissingStatusMedia && failure !is MissingStoragePermission

/** The one-line message the viewer shows for a finished save. */
@StringRes
internal fun statusSaveMessage(result: Result<*>): Int = when {
    result.isSuccess -> R.string.status_saved_toast
    result.exceptionOrNull() is MissingStoragePermission -> R.string.storage_permission_required
    else -> R.string.status_save_failed
}
