package com.example.mediaarchiver.ui.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.mediaarchiver.data.db.DownloadEntity
import com.example.mediaarchiver.data.queue.BulkQueueRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LibraryUiState(
    val items: List<DownloadEntity> = emptyList(),
    val pendingDelete: DownloadEntity? = null,
    val message: String? = null
)

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val bulkQueueRepository: BulkQueueRepository
) : ViewModel() {

    private val pendingDelete = MutableStateFlow<DownloadEntity?>(null)
    private val message = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LibraryUiState> = combine(
        bulkQueueRepository.observeLibrary(),
        pendingDelete,
        message
    ) { items, pending, msg ->
        LibraryUiState(
            items = items,
            pendingDelete = pending,
            message = msg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState()
    )

    fun requestDelete(item: DownloadEntity) {
        pendingDelete.value = item
    }

    fun dismissDelete() {
        pendingDelete.value = null
    }

    fun confirmDelete() {
        val target = pendingDelete.value ?: return
        pendingDelete.value = null
        viewModelScope.launch {
            bulkQueueRepository.deleteLibraryItem(target.id)
            message.value = "Removed ${target.fileName}"
        }
    }

    fun showOpenError(text: String) {
        message.value = text
    }

    fun consumeMessage() {
        message.value = null
    }
}
