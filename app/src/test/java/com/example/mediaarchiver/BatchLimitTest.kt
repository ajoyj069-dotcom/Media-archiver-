package com.example.mediaarchiver

import com.example.mediaarchiver.data.model.MediaFilter
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.data.preferences.BatchLimits
import com.example.mediaarchiver.data.queue.StagingRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class BatchLimitTest {

    private fun photo(idx: Int) = MediaItem(
        id = "p_$idx",
        title = "Photo $idx",
        fileName = "photo_$idx.jpg",
        sourceUri = "https://example.org/p$idx.jpg",
        mediaType = MediaType.IMAGE,
        mimeType = "image/jpeg",
        sourceKind = SourceKind.DIRECT_URL
    )

    private fun video(idx: Int) = MediaItem(
        id = "v_$idx",
        title = "Video $idx",
        fileName = "video_$idx.mp4",
        sourceUri = "https://example.org/v$idx.mp4",
        mediaType = MediaType.VIDEO,
        mimeType = "video/mp4",
        sourceKind = SourceKind.DIRECT_URL
    )

    @Test
    fun `applyBatchLimits caps photos and videos independently`() {
        val mixed = listOf(photo(1), video(1), photo(2), photo(3), video(2), video(3), photo(4))
        val result = StagingRepository.applyBatchLimits(
            items = mixed,
            limits = BatchLimits(maxPhotos = 2, maxVideos = 1)
        )

        assertEquals(listOf("p_1", "v_1", "p_2"), result.allowedItems.map { it.id })
        assertEquals(2, result.heldBackPhotos)
        assertEquals(2, result.heldBackVideos)
        assertEquals(4, result.totalHeldBack)
    }

    @Test
    fun `applyBatchLimits treats zero as unlimited`() {
        val mixed = listOf(photo(1), photo(2), photo(3), video(1), video(2))
        val result = StagingRepository.applyBatchLimits(
            items = mixed,
            limits = BatchLimits(maxPhotos = 0, maxVideos = 1)
        )

        assertEquals(4, result.allowedItems.size)
        assertEquals(0, result.heldBackPhotos)
        assertEquals(1, result.heldBackVideos)
    }

    @Test
    fun `selectUpToLimits respects active media filter`() {
        val repo = StagingRepository()
        val staged = listOf(photo(1), photo(2), photo(3), video(1), video(2), video(3))
        repo.stageItems(staged, "Test")

        repo.selectUpToLimits(MediaFilter.PHOTOS, BatchLimits(maxPhotos = 2, maxVideos = 1))
        assertEquals(setOf("p_1", "p_2"), repo.state.value.selectedIds)

        repo.selectUpToLimits(MediaFilter.VIDEOS, BatchLimits(maxPhotos = 2, maxVideos = 2))
        assertEquals(setOf("v_1", "v_2"), repo.state.value.selectedIds)
    }

    @Test
    fun `BatchLimits formatCompact renders infinity for unlimited`() {
        assertEquals("25P · 10V", BatchLimits(25, 10).formatCompact())
        assertEquals("∞P · 5V", BatchLimits(0, 5).formatCompact())
        assertEquals("∞P · ∞V", BatchLimits(0, 0).formatCompact())
    }
}
