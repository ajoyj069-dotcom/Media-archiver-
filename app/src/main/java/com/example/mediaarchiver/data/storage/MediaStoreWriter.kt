package com.example.mediaarchiver.data.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.R
import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaType
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Active Scoped Storage write handle returned by [MediaStoreWriter.openPending].
 * Always call [commit] on success or [abort] on failure/cancellation.
 */
data class PendingMediaTarget(
    val uri: Uri,
    val relativePath: String,
    val outputStream: OutputStream
)

/**
 * Writes media exclusively through Android Scoped Storage (MediaStore):
 * - Images -> `Pictures/<AppName>/`
 * - Videos -> `Movies/<AppName>/`
 *
 * Uses `IS_PENDING = 1` while bytes are streaming so galleries ignore incomplete files,
 * flips `IS_PENDING = 0` atomically on completion, and removes partial rows on any failure
 * or coroutine cancellation.
 */
fun interface MediaUriDeleter {
    fun deleteMediaUri(uriString: String?): Boolean
}

@Singleton
class MediaStoreWriter @Inject constructor(
    @ApplicationContext private val context: Context,
    private val contentResolver: ContentResolver
) : MediaUriDeleter {
    private val appFolderName: String
        get() = context.getString(R.string.app_name)
            .replace(Regex("""[\\/:*?"<>|]"""), "")
            .trim()
            .ifBlank { "Media Archiver" }

    fun openPending(
        displayName: String,
        mimeType: String,
        mediaType: MediaType
    ): PendingMediaTarget {
        val safeName = MediaClassifier.sanitizeFileName(displayName).ifBlank {
            if (mediaType == MediaType.IMAGE) "image.jpg" else "video.mp4"
        }

        val collectionUri = when (mediaType) {
            MediaType.IMAGE -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            MediaType.VIDEO -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        }

        val baseDir = when (mediaType) {
            MediaType.IMAGE -> Environment.DIRECTORY_PICTURES
            MediaType.VIDEO -> Environment.DIRECTORY_MOVIES
        }
        val relativePath = "$baseDir/$appFolderName/"

        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }

        val targetUri = contentResolver.insert(collectionUri, values)
            ?: throw IOException("MediaStore refused to create entry for $safeName")

        val outputStream = try {
            contentResolver.openOutputStream(targetUri, "w")
                ?: throw IOException("Unable to open OutputStream for $targetUri")
        } catch (ex: Exception) {
            safeDelete(targetUri)
            throw ex
        }

        return PendingMediaTarget(
            uri = targetUri,
            relativePath = relativePath,
            outputStream = outputStream
        )
    }

    /**
     * Publishes a completed media row by clearing `IS_PENDING = 0` and recording its final byte size.
     */
    fun commit(target: PendingMediaTarget, bytesWritten: Long) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                if (bytesWritten > 0L) {
                    put(MediaStore.MediaColumns.SIZE, bytesWritten)
                }
            }
            contentResolver.update(target.uri, values, null, null)
        }
    }

    /**
     * Deletes a partial/failed MediaStore row so corrupt files never linger in the user's gallery.
     */
    fun abort(target: PendingMediaTarget) {
        runCatching { target.outputStream.close() }
        safeDelete(target.uri)
    }

    /**
     * Deletes a previously saved MediaStore URI when the user removes an item from the Library.
     */
    override fun deleteMediaUri(uriString: String?): Boolean {
        if (uriString.isNullOrBlank()) return false
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        return safeDelete(uri) > 0
    }

    private fun safeDelete(uri: Uri): Int =
        runCatching { contentResolver.delete(uri, null, null) }.getOrDefault(0)
}
