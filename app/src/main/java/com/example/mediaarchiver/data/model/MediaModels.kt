package com.example.mediaarchiver.data.model

import kotlinx.serialization.Serializable

/**
 * Lifecycle state of a single media download/extraction job.
 */
@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    COMPLETED,
    FAILED,
    CANCELLED;

    val isTerminal: Boolean
        get() = this == COMPLETED || this == FAILED || this == CANCELLED

    val isActive: Boolean
        get() = this == QUEUED || this == DOWNLOADING
}

/**
 * Supported media categories saved to Scoped Storage collections.
 */
@Serializable
enum class MediaType {
    IMAGE,
    VIDEO
}

/**
 * How a [MediaItem] is sourced during background execution.
 */
@Serializable
enum class SourceKind {
    /** Remote direct HTTP/HTTPS media asset fetched via OkHttp. */
    DIRECT_URL,

    /** Entry stored inside a user-picked local SAF ZIP archive. */
    ZIP_ENTRY
}

/**
 * Filter chips on the Selection Grid screen.
 */
enum class MediaFilter {
    ALL,
    PHOTOS,
    VIDEOS
}

/**
 * Normalized, selectable media item produced by any [com.example.mediaarchiver.data.source.MediaSourceAdapter].
 *
 * For [SourceKind.DIRECT_URL], [sourceUri] is the normalized HTTP/HTTPS URL and [archiveEntryPath] is null.
 * For [SourceKind.ZIP_ENTRY], [sourceUri] is the persisted SAF `content://` URI of the ZIP file and
 * [archiveEntryPath] is the validated entry path inside the archive.
 */
@Serializable
data class MediaItem(
    val id: String,
    val title: String,
    val fileName: String,
    val sourceUri: String,
    val mediaType: MediaType,
    val mimeType: String,
    val sourceKind: SourceKind,
    val archiveEntryPath: String? = null,
    val thumbnailUrl: String? = null,
    val sizeBytes: Long? = null,
    val sourceLabel: String = "Direct URL"
) {
    /**
     * Stable key used by [com.example.mediaarchiver.data.queue.BulkQueueRepository]
     * to prevent duplicate active or completed entries.
     */
    val dedupKey: String
        get() = when (sourceKind) {
            SourceKind.DIRECT_URL -> "url:${sourceUri.trim()}"
            SourceKind.ZIP_ENTRY -> "zip:${sourceUri.trim()}#${archiveEntryPath.orEmpty().trim()}"
        }
}
