package com.example.mediaarchiver.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.example.mediaarchiver.data.model.DownloadStatus
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind

/**
 * Persisted download job row tracked across WorkManager retries and process deaths.
 */
@Entity(
    tableName = "downloads",
    indices = [
        Index(value = ["dedup_key"], unique = true),
        Index(value = ["status"]),
        Index(value = ["updated_at"])
    ]
)
data class DownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "dedup_key")
    val dedupKey: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "file_name")
    val fileName: String,
    @ColumnInfo(name = "source_uri")
    val sourceUri: String,
    @ColumnInfo(name = "source_kind")
    val sourceKind: SourceKind,
    @ColumnInfo(name = "archive_entry_path")
    val archiveEntryPath: String? = null,
    @ColumnInfo(name = "source_label")
    val sourceLabel: String = "Direct URL",
    @ColumnInfo(name = "media_type")
    val mediaType: MediaType,
    @ColumnInfo(name = "mime_type")
    val mimeType: String,
    @ColumnInfo(name = "status")
    val status: DownloadStatus = DownloadStatus.QUEUED,
    @ColumnInfo(name = "progress_percent")
    val progressPercent: Int = 0,
    @ColumnInfo(name = "bytes_downloaded")
    val bytesDownloaded: Long = 0L,
    @ColumnInfo(name = "total_bytes")
    val totalBytes: Long = -1L,
    @ColumnInfo(name = "wifi_only")
    val wifiOnly: Boolean = true,
    @ColumnInfo(name = "attempt_count")
    val attemptCount: Int = 0,
    @ColumnInfo(name = "work_id")
    val workId: String? = null,
    @ColumnInfo(name = "media_store_uri")
    val mediaStoreUri: String? = null,
    @ColumnInfo(name = "relative_path")
    val relativePath: String? = null,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),
    @ColumnInfo(name = "completed_at")
    val completedAt: Long? = null
)

class DownloadTypeConverters {
    @TypeConverter
    fun fromStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toStatus(value: String): DownloadStatus =
        DownloadStatus.entries.firstOrNull { it.name == value } ?: DownloadStatus.QUEUED

    @TypeConverter
    fun fromMediaType(value: MediaType): String = value.name

    @TypeConverter
    fun toMediaType(value: String): MediaType =
        MediaType.entries.firstOrNull { it.name == value } ?: MediaType.IMAGE

    @TypeConverter
    fun fromSourceKind(value: SourceKind): String = value.name

    @TypeConverter
    fun toSourceKind(value: String): SourceKind =
        SourceKind.entries.firstOrNull { it.name == value } ?: SourceKind.DIRECT_URL
}
