package com.example.mediaarchiver.data.queue

import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.data.worker.MediaDownloadWorker
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Abstraction over WorkManager scheduling so [BulkQueueRepository] stays clean and unit-testable.
 */
interface DownloadWorkScheduler {
    fun enqueue(downloadId: Long, sourceKind: SourceKind, wifiOnly: Boolean): String
    fun cancel(downloadId: Long)
}

@Singleton
class WorkManagerDownloadScheduler @Inject constructor(
    private val workManager: WorkManager
) : DownloadWorkScheduler {

    override fun enqueue(downloadId: Long, sourceKind: SourceKind, wifiOnly: Boolean): String {
        val networkType = when {
            sourceKind != SourceKind.DIRECT_URL -> NetworkType.NOT_REQUIRED
            wifiOnly -> NetworkType.UNMETERED
            else -> NetworkType.CONNECTED
        }

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(networkType)
            .build()

        val request = OneTimeWorkRequestBuilder<MediaDownloadWorker>()
            .setInputData(workDataOf(MediaDownloadWorker.KEY_DOWNLOAD_ID to downloadId))
            .setConstraints(constraints)
            .setBackoffCriteria(
                BackoffPolicy.EXPONENTIAL,
                INITIAL_BACKOFF_SECONDS,
                TimeUnit.SECONDS
            )
            .addTag(MediaDownloadWorker.WORK_TAG)
            .build()

        workManager.enqueueUniqueWork(
            MediaDownloadWorker.uniqueWorkName(downloadId),
            ExistingWorkPolicy.REPLACE,
            request
        )
        return request.id.toString()
    }

    override fun cancel(downloadId: Long) {
        workManager.cancelUniqueWork(MediaDownloadWorker.uniqueWorkName(downloadId))
    }

    private companion object {
        const val INITIAL_BACKOFF_SECONDS = 15L
    }
}
