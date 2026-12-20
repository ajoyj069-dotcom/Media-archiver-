package com.example.mediaarchiver.ui.selection

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mediaarchiver.data.model.MediaFilter
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.preferences.ArchiverPreferences
import com.example.mediaarchiver.data.preferences.BatchLimits
import com.example.mediaarchiver.data.queue.BulkQueueRepository
import com.example.mediaarchiver.data.queue.StagingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SelectionUiState(
    val allItems: List<MediaItem> = emptyList(),
    val visibleItems: List<MediaItem> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val activeFilter: MediaFilter = MediaFilter.ALL,
    val sourceSummary: String? = null,
    val wifiOnly: Boolean = true,
    val batchLimits: BatchLimits = BatchLimits(),
    val showLimitsDialog: Boolean = false,
    val isEnqueueing: Boolean = false,
    val statusMessage: String? = null
) {
    val selectedCount: Int get() = selectedIds.size
    val photoCount: Int get() = allItems.count { it.mediaType == MediaType.IMAGE }
    val videoCount: Int get() = allItems.count { it.mediaType == MediaType.VIDEO }
    val selectedPhotoCount: Int get() = allItems.count { it.id in selectedIds && it.mediaType == MediaType.IMAGE }
    val selectedVideoCount: Int get() = allItems.count { it.id in selectedIds && it.mediaType == MediaType.VIDEO }
    val singleClickPreviewCount: Int
        get() = StagingRepository.applyBatchLimits(
            allItems.filter { it.id in selectedIds },
            batchLimits
        ).allowedItems.size
}

sealed interface SelectionEvent {
    data object NavigateToQueue : SelectionEvent
}

@HiltViewModel
class SelectionViewModel @Inject constructor(
    private val stagingRepository: StagingRepository,
    private val bulkQueueRepository: BulkQueueRepository,
    private val preferences: ArchiverPreferences
) : ViewModel() {

    private val activeFilter = MutableStateFlow(MediaFilter.ALL)
    private val isEnqueueing = MutableStateFlow(false)
    private val showLimitsDialog = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    private val basePrefsFlow = combine(
        preferences.wifiOnlyFlow,
        preferences.batchLimitsFlow,
        showLimitsDialog
    ) { wifiOnly, limits, showDialog ->
        Triple(wifiOnly, limits, showDialog)
    }

    val uiState: StateFlow<SelectionUiState> = combine(
        stagingRepository.state,
        activeFilter,
        basePrefsFlow,
        isEnqueueing,
        statusMessage
    ) { staging, filter, prefsTriple, enqueueing, message ->
        val (wifiOnly, limits, showDialog) = prefsTriple
        SelectionUiState(
            allItems = staging.items,
            visibleItems = StagingRepository.filterItems(staging.items, filter),
            selectedIds = staging.selectedIds,
            activeFilter = filter,
            sourceSummary = staging.sourceSummary,
            wifiOnly = wifiOnly,
            batchLimits = limits,
            showLimitsDialog = showDialog,
            isEnqueueing = enqueueing,
            statusMessage = message
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SelectionUiState()
    )

    private val _events = MutableSharedFlow<SelectionEvent>()
    val events: SharedFlow<SelectionEvent> = _events.asSharedFlow()

    fun setFilter(filter: MediaFilter) {
        activeFilter.value = filter
    }

    fun toggleItem(itemId: String) {
        stagingRepository.toggleSelection(itemId)
    }

    fun selectAllVisible() {
        stagingRepository.selectAllVisible(activeFilter.value)
    }

    fun selectUpToBatchLimits() {
        val limits = uiState.value.batchLimits
        stagingRepository.selectUpToLimits(activeFilter.value, limits)
    }

    fun clearSelection() {
        stagingRepository.clearSelection()
    }

    fun discardStagedBatch() {
        stagingRepository.clearAll()
        statusMessage.value = null
    }

    fun toggleWifiOnly(enabled: Boolean) {
        viewModelScope.launch {
            preferences.setWifiOnly(enabled)
        }
    }

    fun setLimitsDialogVisible(visible: Boolean) {
        showLimitsDialog.value = visible
    }

    fun setMaxPhotosPerBatch(limit: Int) {
        viewModelScope.launch {
            preferences.setMaxPhotos(limit)
        }
    }

    fun setMaxVideosPerBatch(limit: Int) {
        viewModelScope.launch {
            preferences.setMaxVideos(limit)
        }
    }

    fun consumeMessage() {
        statusMessage.value = null
    }

    fun downloadSelected() {
        val current = uiState.value
        val chosen = current.allItems.filter { it.id in current.selectedIds }
        if (chosen.isEmpty() || current.isEnqueueing) return

        val limited = StagingRepository.applyBatchLimits(chosen, current.batchLimits)
        val batchToEnqueue = limited.allowedItems
        if (batchToEnqueue.isEmpty()) return

        viewModelScope.launch {
            isEnqueueing.value = true
            val summary = bulkQueueRepository.enqueueItems(
                items = batchToEnqueue,
                wifiOnly = current.wifiOnly
            )
            stagingRepository.removeItems(batchToEnqueue.map { it.id }.toSet())
            isEnqueueing.value = false

            val parts = buildList {
                if (summary.enqueuedCount > 0) add("Queued ${summary.enqueuedCount}")
                if (summary.skippedDuplicateCount > 0) add("${summary.skippedDuplicateCount} duplicate skipped")
                if (limited.totalHeldBack > 0) {
                    add("${limited.totalHeldBack} kept staged (limit reached)")
                }
            }
            statusMessage.value = parts.joinToString(" · ").ifBlank { "No items queued" }
            if (limited.totalHeldBack == 0) {
                _events.emit(SelectionEvent.NavigateToQueue)
            }
        }
    }
}
