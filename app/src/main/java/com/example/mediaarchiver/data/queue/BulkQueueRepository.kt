package com.example.mediaarchiver.data.queue

import com.example.mediaarchiver.data.db.DownloadDao
import com.example.mediaarchiver.data.db.DownloadEntity
import com.example.mediaarchiver.data.model.DownloadStatus
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.storage.MediaUriDeleter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Summary returned when enqueueing one or more [MediaItem] rows.
 */
data class EnqueueSummary(
    val enqueuedCount: Int,
    val skippedDuplicateCount: Int,
    val deferredCount: Int
)

/**
 * Coordinates bulk enqueueing, deduplication, concurrency guards, pause/cancel/retry,
 * and library deletion across Room and WorkManager.
 */
@Singleton
class BulkQueueRepository @Inject constructor(
    private val downloadDao: DownloadDao,
    private val workScheduler: DownloadWorkScheduler,
    private val mediaStoreWriter: MediaUriDeleter
) {
    private val enqueueMutex = Mutex()

    fun observeQueue(): Flow<List<DownloadEntity>> = downloadDao.observeQueueItems()

    fun observeLibrary(): Flow<List<DownloadEntity>> = downloadDao.observeCompletedItems()

    fun observeAll(): Flow<List<DownloadEntity>> = downloadDao.observeAll()

    suspend fun enqueueSingle(item: MediaItem, wifiOnly: Boolean): EnqueueSummary =
        enqueueItems(listOf(item), wifiOnly)

    /**
     * Inserts items into Room with unique `dedup_key` protection and schedules WorkManager jobs.
     * Existing `QUEUED`, `DOWNLOADING`, or `COMPLETED` duplicates are skipped cleanly.
     * Existing `FAILED` or `CANCELLED` duplicates are reset and re-enqueued.
     */
    suspend fun enqueueItems(
        items: List<MediaItem>,
        wifiOnly: Boolean
    ): EnqueueSummary = enqueueMutex.withLock {
        var enqueued = 0
        var skipped = 0
        var deferred = 0

        val distinctItems = items.distinctBy { it.dedupKey }
        skipped += items.size - distinctItems.size

        var activeCount = downloadDao.countActive()

        for (item in distinctItems) {
            val existing = downloadDao.getByDedupKey(item.dedupKey)
            if (existing != null) {
                when (existing.status) {
                    DownloadStatus.QUEUED,
                    DownloadStatus.DOWNLOADING,
                    DownloadStatus.COMPLETED -> {
                        skipped++
                        continue
                    }
                    DownloadStatus.FAILED,
                    DownloadStatus.CANCELLED -> {
                        val workId = if (activeCount < MAX_CONCURRENT_SCHEDULED) {
                            activeCount++
                            workScheduler.enqueue(existing.id, existing.sourceKind, wifiOnly)
                        } else {
                            deferred++
                            null
                        }
                        downloadDao.resetForRetry(
                            id = existing.id,
                            wifiOnly = wifiOnly,
                            workId = workId
                        )
                        enqueued++
                    }
                }
            } else {
                val now = System.currentTimeMillis()
                val entity = DownloadEntity(
                    dedupKey = item.dedupKey,
                    title = item.title,
                    fileName = item.fileName,
                    sourceUri = item.sourceUri,
                    sourceKind = item.sourceKind,
                    archiveEntryPath = item.archiveEntryPath,
                    sourceLabel = item.sourceLabel,
                    mediaType = item.mediaType,
                    mimeType = item.mimeType,
                    status = DownloadStatus.QUEUED,
                    progressPercent = 0,
                    bytesDownloaded = 0L,
                    totalBytes = item.sizeBytes ?: -1L,
                    wifiOnly = wifiOnly,
                    attemptCount = 0,
                    createdAt = now,
                    updatedAt = now
                )
                val insertedId = downloadDao.insertIgnore(entity)
                if (insertedId <= 0L) {
                    skipped++
                    continue
                }
                if (activeCount < MAX_CONCURRENT_SCHEDULED) {
                    activeCount++
                    val workId = workScheduler.enqueue(insertedId, item.sourceKind, wifiOnly)
                    downloadDao.attachWorkId(insertedId, workId)
                } else {
                    deferred++
                }
                enqueued++
            }
        }

        EnqueueSummary(
            enqueuedCount = enqueued,
            skippedDuplicateCount = skipped,
            deferredCount = deferred
        )
    }

    suspend fun pauseOrCancel(downloadId: Long) = enqueueMutex.withLock {
        workScheduler.cancel(downloadId)
        downloadDao.updateStatus(
            id = downloadId,
            status = DownloadStatus.CANCELLED,
            errorMessage = "Paused"
        )
        promoteDeferredIfRoom()
    }

    suspend fun pauseAllActive() = enqueueMutex.withLock {
        val active = downloadDao.getActive()
        for (item in active) {
            workScheduler.cancel(item.id)
            downloadDao.updateStatus(
                id = item.id,
                status = DownloadStatus.CANCELLED,
                errorMessage = "Paused"
            )
        }
    }

    suspend fun retry(downloadId: Long, wifiOnlyOverride: Boolean? = null) = enqueueMutex.withLock {
        val entity = downloadDao.getById(downloadId) ?: return@withLock
        val wifiOnly = wifiOnlyOverride ?: entity.wifiOnly
        val workId = workScheduler.enqueue(entity.id, entity.sourceKind, wifiOnly)
        downloadDao.resetForRetry(id = entity.id, wifiOnly = wifiOnly, workId = workId)
    }

    suspend fun retryAllFailed() = enqueueMutex.withLock {
        val failed = downloadDao.getFailed()
        for (entity in failed) {
            val workId = workScheduler.enqueue(entity.id, entity.sourceKind, entity.wifiOnly)
            downloadDao.resetForRetry(id = entity.id, wifiOnly = entity.wifiOnly, workId = workId)
        }
    }

    suspend fun removeFromQueue(downloadId: Long) = enqueueMutex.withLock {
        workScheduler.cancel(downloadId)
        downloadDao.deleteById(downloadId)
    }

    suspend fun clearFinishedQueueItems() = enqueueMutex.withLock {
        downloadDao.deleteFinishedNonLibrary()
    }

    /**
     * Deletes both the Room history record and the corresponding MediaStore entry.
     */
    suspend fun deleteLibraryItem(downloadId: Long) = enqueueMutex.withLock {
        val entity = downloadDao.getById(downloadId) ?: return@withLock
        mediaStoreWriter.deleteMediaUri(entity.mediaStoreUri)
        downloadDao.deleteById(downloadId)
    }

    private suspend fun promoteDeferredIfRoom() {
        var activeCount = downloadDao.countActive()
        if (activeCount >= MAX_CONCURRENT_SCHEDULED) return
        val unscheduledQueued = downloadDao.getActive().filter {
            it.status == DownloadStatus.QUEUED && it.workId == null
        }
        for (entity in unscheduledQueued) {
            if (activeCount >= MAX_CONCURRENT_SCHEDULED) break
            val workId = workScheduler.enqueue(entity.id, entity.sourceKind, entity.wifiOnly)
            downloadDao.attachWorkId(entity.id, workId)
            activeCount++
        }
    }

    companion object {
        /** Upper bound on simultaneously scheduled WorkManager requests. */
        const val MAX_CONCURRENT_SCHEDULED = 64
    }
}
