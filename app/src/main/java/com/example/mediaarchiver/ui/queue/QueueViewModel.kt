package com.example.mediaarchiver.ui.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mediaarchiver.data.db.DownloadEntity
import com.example.mediaarchiver.data.model.DownloadStatus
import com.example.mediaarchiver.data.queue.BulkQueueRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class QueueUiState(
    val items: List<DownloadEntity> = emptyList(),
    val downloadingCount: Int = 0,
    val queuedCount: Int = 0,
    val failedCount: Int = 0,
    val cancelledCount: Int = 0
) {
    val activeCount: Int get() = downloadingCount + queuedCount
    val hasFinishedItems: Boolean get() = failedCount > 0 || cancelledCount > 0
}

@HiltViewModel
class QueueViewModel @Inject constructor(
    private val bulkQueueRepository: BulkQueueRepository
) : ViewModel() {

    val uiState: StateFlow<QueueUiState> = bulkQueueRepository.observeQueue()
        .map { rows ->
            QueueUiState(
                items = rows,
                downloadingCount = rows.count { it.status == DownloadStatus.DOWNLOADING },
                queuedCount = rows.count { it.status == DownloadStatus.QUEUED },
                failedCount = rows.count { it.status == DownloadStatus.FAILED },
                cancelledCount = rows.count { it.status == DownloadStatus.CANCELLED }
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = QueueUiState()
        )

    fun pauseOrCancel(downloadId: Long) {
        viewModelScope.launch {
            bulkQueueRepository.pauseOrCancel(downloadId)
        }
    }

    fun pauseAll() {
        viewModelScope.launch {
            bulkQueueRepository.pauseAllActive()
        }
    }

    fun retry(downloadId: Long) {
        viewModelScope.launch {
            bulkQueueRepository.retry(downloadId)
        }
    }

    fun retryAllFailed() {
        viewModelScope.launch {
            bulkQueueRepository.retryAllFailed()
        }
    }

    fun remove(downloadId: Long) {
        viewModelScope.launch {
            bulkQueueRepository.removeFromQueue(downloadId)
        }
    }

    fun clearFinished() {
        viewModelScope.launch {
            bulkQueueRepository.clearFinishedQueueItems()
        }
    }
}
