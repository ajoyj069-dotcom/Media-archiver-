package com.example.mediaarchiver.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.ContentResolver
import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.mediaarchiver.data.db.DownloadDao
import com.example.mediaarchiver.data.db.DownloadEntity
import com.example.mediaarchiver.data.model.DownloadStatus
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.data.storage.MediaStoreWriter
import com.example.mediaarchiver.data.storage.PendingMediaTarget
import com.example.mediaarchiver.di.IoDispatcher
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * WorkManager worker that streams either a direct authorized HTTP(S) URL (via OkHttp)
 * or a single entry inside a user-picked local SAF ZIP archive into Scoped Storage MediaStore.
 *
 * Guarantees:
 * - 16 KB buffered streaming
 * - Throttled Room progress updates (~250 ms or >= 2% delta)
 * - `IS_PENDING = 1` during transfer, `IS_PENDING = 0` on success, partial row deletion on error/cancel
 * - Exponential backoff retry for transient network failures up to [MAX_RUN_ATTEMPTS]
 */
@HiltWorker
class MediaDownloadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted workerParams: WorkerParameters,
    private val downloadDao: DownloadDao,
    private val mediaStoreWriter: MediaStoreWriter,
    private val okHttpClient: OkHttpClient,
    private val contentResolver: ContentResolver,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result = withContext(ioDispatcher) {
        val downloadId = inputData.getLong(KEY_DOWNLOAD_ID, -1L)
        if (downloadId <= 0L) {
            return@withContext Result.failure()
        }

        val entity = downloadDao.getById(downloadId)
            ?: return@withContext Result.success()

        if (entity.status == DownloadStatus.COMPLETED || entity.status == DownloadStatus.CANCELLED) {
            return@withContext Result.success()
        }

        val attemptNumber = runAttemptCount + 1
        downloadDao.updateProgress(
            id = entity.id,
            status = DownloadStatus.DOWNLOADING,
            progressPercent = 0,
            bytesDownloaded = 0L,
            totalBytes = entity.totalBytes,
            attemptCount = attemptNumber
        )

        ensureNotificationChannel(applicationContext)
        runCatching {
            setForeground(createForegroundInfo(entity.id.toInt(), entity.fileName, 0, true))
        }.onFailure { err ->
            Log.w(TAG, "Foreground promotion skipped: ${err.message}")
        }

        var pendingTarget: PendingMediaTarget? = null
        try {
            pendingTarget = mediaStoreWriter.openPending(
                displayName = entity.fileName,
                mimeType = entity.mimeType,
                mediaType = entity.mediaType
            )

            val streamResult = when (entity.sourceKind) {
                SourceKind.DIRECT_URL -> streamDirectUrl(entity, pendingTarget, attemptNumber)
                SourceKind.ZIP_ENTRY -> streamZipEntry(entity, pendingTarget, attemptNumber)
                SourceKind.LOCAL_FILE -> streamLocalFile(entity, pendingTarget, attemptNumber)
            }

            mediaStoreWriter.commit(pendingTarget, streamResult.bytesWritten)
            pendingTarget = null // committed; prevent abort in finally

            downloadDao.markCompleted(
                id = entity.id,
                bytesDownloaded = streamResult.bytesWritten,
                totalBytes = streamResult.totalBytes,
                mediaStoreUri = streamResult.uriString,
                relativePath = streamResult.relativePath
            )
            Result.success()
        } catch (cancelled: CancellationException) {
            pendingTarget?.let(mediaStoreWriter::abort)
            // Keep existing CANCELLED state if user explicitly paused/cancelled
            val latest = downloadDao.getById(entity.id)
            if (latest?.status != DownloadStatus.CANCELLED) {
                downloadDao.updateStatus(
                    id = entity.id,
                    status = DownloadStatus.CANCELLED,
                    errorMessage = "Paused by user"
                )
            }
            throw cancelled
        } catch (retryable: RetryableDownloadException) {
            pendingTarget?.let(mediaStoreWriter::abort)
            if (runAttemptCount + 1 < MAX_RUN_ATTEMPTS) {
                Log.w(TAG, "Retryable failure for #${entity.id} (attempt $attemptNumber): ${retryable.message}")
                downloadDao.updateStatus(
                    id = entity.id,
                    status = DownloadStatus.QUEUED,
                    errorMessage = "Retrying: ${retryable.message}"
                )
                Result.retry()
            } else {
                downloadDao.updateStatus(
                    id = entity.id,
                    status = DownloadStatus.FAILED,
                    errorMessage = retryable.message ?: "Download failed after $MAX_RUN_ATTEMPTS attempts"
                )
                Result.failure()
            }
        } catch (fatal: Exception) {
            pendingTarget?.let(mediaStoreWriter::abort)
            Log.e(TAG, "Fatal failure for #${entity.id}", fatal)
            downloadDao.updateStatus(
                id = entity.id,
                status = DownloadStatus.FAILED,
                errorMessage = fatal.message ?: "Unexpected error"
            )
            Result.failure()
        }
    }

    private suspend fun streamDirectUrl(
        entity: DownloadEntity,
        target: PendingMediaTarget,
        attemptNumber: Int
    ): StreamCompletion {
        val request = Request.Builder()
            .url(entity.sourceUri)
            .header("Accept", "*/*")
            .build()

        val call = okHttpClient.newCall(request)
        val response = try {
            call.execute()
        } catch (io: IOException) {
            throw RetryableDownloadException("Network error: ${io.message ?: "connection interrupted"}", io)
        }

        response.use { res ->
            if (!res.isSuccessful) {
                val code = res.code
                if (code == 408 || code == 429 || code in 500..599) {
                    throw RetryableDownloadException("Server temporarily unavailable (HTTP $code)")
                } else {
                    throw IOException("HTTP $code: unable to download authorized resource")
                }
            }

            val body = res.body ?: throw RetryableDownloadException("Empty response body")
            val contentLength = body.contentLength()
            val bytesWritten = copyBuffered(
                inputStream = body.byteStream(),
                outputStream = target.outputStream,
                totalBytes = contentLength,
                entity = entity,
                attemptNumber = attemptNumber
            )

            return StreamCompletion(
                bytesWritten = bytesWritten,
                totalBytes = if (contentLength > 0L) contentLength else bytesWritten,
                uriString = target.uri.toString(),
                relativePath = target.relativePath
            )
        }
    }

    private suspend fun streamZipEntry(
        entity: DownloadEntity,
        target: PendingMediaTarget,
        attemptNumber: Int
    ): StreamCompletion {
        val expectedEntry = entity.archiveEntryPath
            ?: throw IOException("Missing archive entry path")
        val archiveUri = Uri.parse(entity.sourceUri)

        val zipStream = contentResolver.openInputStream(archiveUri)
            ?: throw IOException("Archive file is no longer accessible. Re-import the ZIP file.")

        zipStream.use { raw ->
            ZipInputStream(raw.buffered(BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    currentCoroutineContext().ensureActive()
                    if (!entry.isDirectory && entry.name == expectedEntry) {
                        val totalBytes = entry.size.takeIf { it > 0L } ?: entity.totalBytes
                        val bytesWritten = copyBuffered(
                            inputStream = zis,
                            outputStream = target.outputStream,
                            totalBytes = totalBytes,
                            entity = entity,
                            attemptNumber = attemptNumber
                        )
                        zis.closeEntry()
                        return StreamCompletion(
                            bytesWritten = bytesWritten,
                            totalBytes = if (totalBytes > 0L) totalBytes else bytesWritten,
                            uriString = target.uri.toString(),
                            relativePath = target.relativePath
                        )
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
        throw IOException("Entry '$expectedEntry' was not found in the archive.")
    }

    private suspend fun streamLocalFile(
        entity: DownloadEntity,
        target: PendingMediaTarget,
        attemptNumber: Int
    ): StreamCompletion {
        val sourceUri = Uri.parse(entity.sourceUri)
        if (sourceUri.scheme != "file") {
            throw IOException("The local media file reference is invalid.")
        }
        val sourceFile = File(
            sourceUri.path ?: throw IOException("The local media file path is missing.")
        ).canonicalFile
        val appFiles = applicationContext.filesDir.canonicalFile
        if (!sourceFile.path.startsWith(appFiles.path + File.separator) || !sourceFile.isFile) {
            throw IOException("The local media file is no longer available.")
        }

        val totalBytes = sourceFile.length()
        val bytesWritten = FileInputStream(sourceFile).use { input ->
            copyBuffered(
                inputStream = input,
                outputStream = target.outputStream,
                totalBytes = totalBytes,
                entity = entity,
                attemptNumber = attemptNumber
            )
        }
        return StreamCompletion(
            bytesWritten = bytesWritten,
            totalBytes = totalBytes.takeIf { it > 0L } ?: bytesWritten,
            uriString = target.uri.toString(),
            relativePath = target.relativePath
        )
    }

    private suspend fun copyBuffered(
        inputStream: InputStream,
        outputStream: java.io.OutputStream,
        totalBytes: Long,
        entity: DownloadEntity,
        attemptNumber: Int
    ): Long {
        val buffer = ByteArray(BUFFER_SIZE)
        var bytesWritten = 0L
        var lastEmitTimeMs = 0L
        var lastEmitPercent = -1

        BufferedOutputStream(outputStream, BUFFER_SIZE).use { bufferedOut ->
            while (true) {
                currentCoroutineContext().ensureActive()
                if (isStopped) throw CancellationException("Worker stopped")

                val read = inputStream.read(buffer)
                if (read == -1) break

                bufferedOut.write(buffer, 0, read)
                bytesWritten += read

                val now = SystemClock.elapsedRealtime()
                val percent = if (totalBytes > 0L) {
                    ((bytesWritten * 100L) / totalBytes).toInt().coerceIn(0, 99)
                } else {
                    0
                }

                val timeElapsed = now - lastEmitTimeMs >= PROGRESS_THROTTLE_MS
                val percentJumped = percent >= lastEmitPercent + 2
                if (timeElapsed || percentJumped) {
                    lastEmitTimeMs = now
                    lastEmitPercent = percent
                    downloadDao.updateProgress(
                        id = entity.id,
                        status = DownloadStatus.DOWNLOADING,
                        progressPercent = percent,
                        bytesDownloaded = bytesWritten,
                        totalBytes = totalBytes,
                        attemptCount = attemptNumber
                    )
                    runCatching {
                        setForeground(
                            createForegroundInfo(
                                notificationId = entity.id.toInt(),
                                fileName = entity.fileName,
                                progress = percent,
                                indeterminate = totalBytes <= 0L
                            )
                        )
                    }
                }
            }
            bufferedOut.flush()
        }
        return bytesWritten
    }

    private fun createForegroundInfo(
        notificationId: Int,
        fileName: String,
        progress: Int,
        indeterminate: Boolean
    ): ForegroundInfo {
        val cancelIntent = WorkManager.getInstance(applicationContext)
            .createCancelPendingIntent(id)

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setContentTitle(applicationContext.getString(R.string.notification_download_title, fileName))
            .setContentText(if (indeterminate) "Streaming media…" else "$progress% complete")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                applicationContext.getString(R.string.notification_download_cancel),
                cancelIntent
            )
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                NOTIFICATION_ID_BASE + (notificationId % 10_000),
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            ForegroundInfo(
                NOTIFICATION_ID_BASE + (notificationId % 10_000),
                notification
            )
        }
    }

    private data class StreamCompletion(
        val bytesWritten: Long,
        val totalBytes: Long,
        val uriString: String,
        val relativePath: String
    )

    private class RetryableDownloadException(
        message: String,
        cause: Throwable? = null
    ) : IOException(message, cause)

    companion object {
        const val KEY_DOWNLOAD_ID = "download_id"
        const val CHANNEL_ID = "media_archiver_downloads"
        const val WORK_TAG = "media_archiver_download_job"
        const val BUFFER_SIZE = 16 * 1024 // 16 KB streaming buffer
        const val PROGRESS_THROTTLE_MS = 250L
        const val MAX_RUN_ATTEMPTS = 3
        private const val NOTIFICATION_ID_BASE = 4100
        private const val TAG = "MediaDownloadWorker"

        fun uniqueWorkName(downloadId: Long): String = "download_$downloadId"

        fun ensureNotificationChannel(context: Context) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = context.getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
