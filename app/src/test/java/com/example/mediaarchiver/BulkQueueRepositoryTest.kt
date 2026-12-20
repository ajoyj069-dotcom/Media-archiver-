package com.example.mediaarchiver

import app.cash.turbine.test
import com.example.mediaarchiver.data.db.DownloadDao
import com.example.mediaarchiver.data.db.DownloadEntity
import com.example.mediaarchiver.data.model.DownloadStatus
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.data.queue.BulkQueueRepository
import com.example.mediaarchiver.data.queue.DownloadWorkScheduler
import com.example.mediaarchiver.data.storage.MediaUriDeleter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BulkQueueRepositoryTest {

    @Test
    fun `enqueue, progress, fail, retry, and complete emit expected queue transitions`() = runTest {
        val fakeDao = FakeDownloadDao()
        val fakeScheduler = FakeWorkScheduler()
        val deletedUris = mutableListOf<String?>()
        val repository = BulkQueueRepository(
            downloadDao = fakeDao,
            workScheduler = fakeScheduler,
            mediaStoreWriter = MediaUriDeleter { uri ->
                deletedUris += uri
                true
            }
        )

        val item = MediaItem(
            id = "id_1",
            title = "Mountain",
            fileName = "mountain.jpg",
            sourceUri = "https://example.org/mountain.jpg",
            mediaType = MediaType.IMAGE,
            mimeType = "image/jpeg",
            sourceKind = SourceKind.DIRECT_URL,
            sizeBytes = 1024L
        )

        repository.observeQueue().test {
            // Initial empty queue
            assertEquals(emptyList<DownloadEntity>(), awaitItem())

            // Enqueue item -> QUEUED (inserted, then workId attached)
            val summary = repository.enqueueSingle(item, wifiOnly = true)
            assertEquals(1, summary.enqueuedCount)
            assertEquals(0, summary.skippedDuplicateCount)
            val inserted = awaitItem()
            assertEquals(1, inserted.size)
            assertEquals(DownloadStatus.QUEUED, inserted.first().status)
            val scheduled = awaitItem()
            assertEquals("work-${inserted.first().id}-1", scheduled.first().workId)
            val id = scheduled.first().id

            // Duplicate enqueue is skipped cleanly
            val dupSummary = repository.enqueueSingle(item, wifiOnly = true)
            assertEquals(0, dupSummary.enqueuedCount)
            assertEquals(1, dupSummary.skippedDuplicateCount)

            // Worker starts -> DOWNLOADING
            fakeDao.updateProgress(id, DownloadStatus.DOWNLOADING, 45, 450L, 1024L, 1)
            val downloading = awaitItem().first()
            assertEquals(DownloadStatus.DOWNLOADING, downloading.status)
            assertEquals(45, downloading.progressPercent)

            // Simulate failure -> FAILED
            fakeDao.updateStatus(id, DownloadStatus.FAILED, "HTTP 503")
            assertEquals(DownloadStatus.FAILED, awaitItem().first().status)

            // User retries -> QUEUED again
            repository.retry(id, wifiOnlyOverride = false)
            val retried = awaitItem().first()
            assertEquals(DownloadStatus.QUEUED, retried.status)
            assertEquals(false, retried.wifiOnly)
            assertEquals(2, fakeScheduler.enqueuedIds.size)

            // Worker completes -> leaves active queue
            fakeDao.markCompleted(
                id = id,
                bytesDownloaded = 1024L,
                totalBytes = 1024L,
                mediaStoreUri = "content://media/external/images/media/99",
                relativePath = "Pictures/Media Archiver/"
            )
            assertTrue(awaitItem().isEmpty())

            cancelAndIgnoreRemainingEvents()
        }

        // Verify item appears in library and deletes both MediaStore URI & DB row
        repository.observeLibrary().test {
            val saved = awaitItem()
            assertEquals(1, saved.size)
            repository.deleteLibraryItem(saved.first().id)
            assertTrue(awaitItem().isEmpty())
            assertEquals(listOf("content://media/external/images/media/99"), deletedUris)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `pauseOrCancel marks item CANCELLED and cancels scheduled work`() = runTest {
        val fakeDao = FakeDownloadDao()
        val fakeScheduler = FakeWorkScheduler()
        val repository = BulkQueueRepository(
            downloadDao = fakeDao,
            workScheduler = fakeScheduler,
            mediaStoreWriter = MediaUriDeleter { true }
        )

        val item = MediaItem(
            id = "id_2",
            title = "Clip",
            fileName = "clip.mp4",
            sourceUri = "https://example.org/clip.mp4",
            mediaType = MediaType.VIDEO,
            mimeType = "video/mp4",
            sourceKind = SourceKind.DIRECT_URL
        )

        repository.observeQueue().test {
            assertTrue(awaitItem().isEmpty())
            repository.enqueueSingle(item, wifiOnly = true)
            val insertedId = awaitItem().first().id
            val attached = awaitItem().first()
            assertEquals(insertedId, attached.id)
            assertEquals("work-$insertedId-1", attached.workId)

            repository.pauseOrCancel(insertedId)
            val paused = awaitItem().first()
            assertEquals(DownloadStatus.CANCELLED, paused.status)
            assertTrue(insertedId in fakeScheduler.cancelledIds)
            cancelAndIgnoreRemainingEvents()
        }
    }

    private class FakeWorkScheduler : DownloadWorkScheduler {
        val enqueuedIds = mutableListOf<Long>()
        val cancelledIds = mutableListOf<Long>()

        override fun enqueue(downloadId: Long, sourceKind: SourceKind, wifiOnly: Boolean): String {
            enqueuedIds += downloadId
            return "work-$downloadId-${enqueuedIds.size}"
        }

        override fun cancel(downloadId: Long) {
            cancelledIds += downloadId
        }
    }

    private class FakeDownloadDao : DownloadDao {
        private var nextId = 1L
        private val rows = MutableStateFlow<List<DownloadEntity>>(emptyList())

        override fun observeAll(): Flow<List<DownloadEntity>> = rows

        override fun observeQueueItems(): Flow<List<DownloadEntity>> =
            rows.map { list -> list.filter { it.status != DownloadStatus.COMPLETED } }

        override fun observeCompletedItems(): Flow<List<DownloadEntity>> =
            rows.map { list -> list.filter { it.status == DownloadStatus.COMPLETED } }

        override fun observeByStatus(status: DownloadStatus): Flow<List<DownloadEntity>> =
            rows.map { list -> list.filter { it.status == status } }

        override suspend fun getById(id: Long): DownloadEntity? =
            rows.value.firstOrNull { it.id == id }

        override suspend fun getByDedupKey(dedupKey: String): DownloadEntity? =
            rows.value.firstOrNull { it.dedupKey == dedupKey }

        override suspend fun countActive(): Int =
            rows.value.count { it.status.isActive }

        override suspend fun getFailed(): List<DownloadEntity> =
            rows.value.filter { it.status == DownloadStatus.FAILED }

        override suspend fun getActive(): List<DownloadEntity> =
            rows.value.filter { it.status.isActive }

        override suspend fun insertIgnore(entity: DownloadEntity): Long {
            if (rows.value.any { it.dedupKey == entity.dedupKey }) return -1L
            val assignedId = nextId++
            rows.update { it + entity.copy(id = assignedId) }
            return assignedId
        }

        override suspend fun attachWorkId(id: Long, workId: String, updatedAt: Long) {
            rows.update { list ->
                list.map { if (it.id == id) it.copy(workId = workId, updatedAt = updatedAt) else it }
            }
        }

        override suspend fun updateProgress(
            id: Long,
            status: DownloadStatus,
            progressPercent: Int,
            bytesDownloaded: Long,
            totalBytes: Long,
            attemptCount: Int,
            updatedAt: Long
        ) {
            rows.update { list ->
                list.map {
                    if (it.id == id) {
                        it.copy(
                            status = status,
                            progressPercent = progressPercent,
                            bytesDownloaded = bytesDownloaded,
                            totalBytes = totalBytes,
                            attemptCount = attemptCount,
                            errorMessage = null,
                            updatedAt = updatedAt
                        )
                    } else it
                }
            }
        }

        override suspend fun markCompleted(
            id: Long,
            bytesDownloaded: Long,
            totalBytes: Long,
            mediaStoreUri: String,
            relativePath: String,
            completedAt: Long
        ) {
            rows.update { list ->
                list.map {
                    if (it.id == id) {
                        it.copy(
                            status = DownloadStatus.COMPLETED,
                            progressPercent = 100,
                            bytesDownloaded = bytesDownloaded,
                            totalBytes = if (totalBytes > 0) totalBytes else bytesDownloaded,
                            mediaStoreUri = mediaStoreUri,
                            relativePath = relativePath,
                            completedAt = completedAt,
                            updatedAt = completedAt
                        )
                    } else it
                }
            }
        }

        override suspend fun updateStatus(
            id: Long,
            status: DownloadStatus,
            errorMessage: String?,
            updatedAt: Long
        ) {
            rows.update { list ->
                list.map {
                    if (it.id == id) {
                        it.copy(status = status, errorMessage = errorMessage, updatedAt = updatedAt)
                    } else it
                }
            }
        }

        override suspend fun resetForRetry(
            id: Long,
            wifiOnly: Boolean,
            workId: String?,
            updatedAt: Long
        ) {
            rows.update { list ->
                list.map {
                    if (it.id == id) {
                        it.copy(
                            status = DownloadStatus.QUEUED,
                            progressPercent = 0,
                            bytesDownloaded = 0L,
                            errorMessage = null,
                            wifiOnly = wifiOnly,
                            workId = workId,
                            updatedAt = updatedAt
                        )
                    } else it
                }
            }
        }

        override suspend fun deleteById(id: Long) {
            rows.update { list -> list.filterNot { it.id == id } }
        }

        override suspend fun deleteFinishedNonLibrary() {
            rows.update { list ->
                list.filterNot {
                    it.status == DownloadStatus.FAILED || it.status == DownloadStatus.CANCELLED
                }
            }
        }
    }
}
