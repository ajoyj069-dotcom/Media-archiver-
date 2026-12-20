package com.example.mediaarchiver.data.queue

import com.example.mediaarchiver.data.model.MediaFilter
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.preferences.BatchLimits
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

data class StagingState(
    val items: List<MediaItem> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val sourceSummary: String? = null,
    val skippedCount: Int = 0
)

/**
 * Outcome of applying [BatchLimits] to a candidate selection for a single-click download.
 */
data class BatchLimitResult(
    val allowedItems: List<MediaItem>,
    val heldBackPhotos: Int,
    val heldBackVideos: Int
) {
    val totalHeldBack: Int get() = heldBackPhotos + heldBackVideos
}

/**
 * Shared state holder for items staged from the Import screen so the user can filter,
 * multi-select, apply single-click batch limits, and bulk-enqueue them on the Selection Grid.
 */
@Singleton
class StagingRepository @Inject constructor() {

    private val _state = MutableStateFlow(StagingState())
    val state: StateFlow<StagingState> = _state.asStateFlow()

    fun stageItems(
        items: List<MediaItem>,
        sourceSummary: String,
        skippedCount: Int = 0,
        replaceExisting: Boolean = false
    ) {
        _state.update { current ->
            val merged = if (replaceExisting) {
                items.distinctBy { it.dedupKey }
            } else {
                (items + current.items).distinctBy { it.dedupKey }
            }
            val newIds = items.map { it.id }.toSet()
            StagingState(
                items = merged,
                selectedIds = if (replaceExisting) newIds else (current.selectedIds + newIds),
                sourceSummary = sourceSummary,
                skippedCount = skippedCount
            )
        }
    }

    fun toggleSelection(itemId: String) {
        _state.update { current ->
            val next = if (itemId in current.selectedIds) {
                current.selectedIds - itemId
            } else {
                current.selectedIds + itemId
            }
            current.copy(selectedIds = next)
        }
    }

    fun selectAllVisible(filter: MediaFilter) {
        _state.update { current ->
            val visibleIds = filterItems(current.items, filter).map { it.id }.toSet()
            current.copy(selectedIds = current.selectedIds + visibleIds)
        }
    }

    /**
     * Selects visible items up to [limits] for photos and videos in a single click.
     */
    fun selectUpToLimits(filter: MediaFilter, limits: BatchLimits) {
        _state.update { current ->
            val visible = filterItems(current.items, filter)
            val limited = applyBatchLimits(visible, limits)
            current.copy(selectedIds = limited.allowedItems.map { it.id }.toSet())
        }
    }

    fun clearSelection() {
        _state.update { it.copy(selectedIds = emptySet()) }
    }

    fun removeItems(itemIds: Set<String>) {
        _state.update { current ->
            current.copy(
                items = current.items.filterNot { it.id in itemIds },
                selectedIds = current.selectedIds - itemIds
            )
        }
    }

    fun clearAll() {
        _state.value = StagingState()
    }

    companion object {
        fun filterItems(items: List<MediaItem>, filter: MediaFilter): List<MediaItem> =
            when (filter) {
                MediaFilter.ALL -> items
                MediaFilter.PHOTOS -> items.filter { it.mediaType == MediaType.IMAGE }
                MediaFilter.VIDEOS -> items.filter { it.mediaType == MediaType.VIDEO }
            }

        /**
         * Caps [items] to at most `limits.maxPhotos` images and `limits.maxVideos` videos.
         * A limit of `0` means unlimited for that media type.
         */
        fun applyBatchLimits(items: List<MediaItem>, limits: BatchLimits): BatchLimitResult {
            val allowed = mutableListOf<MediaItem>()
            var photosTaken = 0
            var videosTaken = 0
            var heldPhotos = 0
            var heldVideos = 0

            for (item in items) {
                when (item.mediaType) {
                    MediaType.IMAGE -> {
                        if (limits.maxPhotos <= 0 || photosTaken < limits.maxPhotos) {
                            allowed += item
                            photosTaken++
                        } else {
                            heldPhotos++
                        }
                    }
                    MediaType.VIDEO -> {
                        if (limits.maxVideos <= 0 || videosTaken < limits.maxVideos) {
                            allowed += item
                            videosTaken++
                        } else {
                            heldVideos++
                        }
                    }
                }
            }

            return BatchLimitResult(
                allowedItems = allowed,
                heldBackPhotos = heldPhotos,
                heldBackVideos = heldVideos
            )
        }
    }
}
