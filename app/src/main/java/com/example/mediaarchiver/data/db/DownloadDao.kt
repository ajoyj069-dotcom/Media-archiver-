package com.example.mediaarchiver.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.example.mediaarchiver.data.model.DownloadStatus
import kotlinx.coroutines.flow.Flow

@Dao
interface DownloadDao {

    @Query("SELECT * FROM downloads ORDER BY created_at DESC")
    fun observeAll(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status != 'COMPLETED' ORDER BY CASE status WHEN 'DOWNLOADING' THEN 0 WHEN 'QUEUED' THEN 1 WHEN 'FAILED' THEN 2 ELSE 3 END, updated_at DESC")
    fun observeQueueItems(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = 'COMPLETED' ORDER BY completed_at DESC, updated_at DESC")
    fun observeCompletedItems(): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE status = :status ORDER BY updated_at DESC")
    fun observeByStatus(status: DownloadStatus): Flow<List<DownloadEntity>>

    @Query("SELECT * FROM downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): DownloadEntity?

    @Query("SELECT * FROM downloads WHERE dedup_key = :dedupKey LIMIT 1")
    suspend fun getByDedupKey(dedupKey: String): DownloadEntity?

    @Query("SELECT COUNT(*) FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING')")
    suspend fun countActive(): Int

    @Query("SELECT * FROM downloads WHERE status = 'FAILED'")
    suspend fun getFailed(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE status IN ('QUEUED', 'DOWNLOADING')")
    suspend fun getActive(): List<DownloadEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(entity: DownloadEntity): Long

    @Query("UPDATE downloads SET work_id = :workId, updated_at = :updatedAt WHERE id = :id")
    suspend fun attachWorkId(id: Long, workId: String, updatedAt: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            progress_percent = :progressPercent,
            bytes_downloaded = :bytesDownloaded,
            total_bytes = :totalBytes,
            attempt_count = :attemptCount,
            error_message = NULL,
            updated_at = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        status: DownloadStatus,
        progressPercent: Int,
        bytesDownloaded: Long,
        totalBytes: Long,
        attemptCount: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'COMPLETED',
            progress_percent = 100,
            bytes_downloaded = :bytesDownloaded,
            total_bytes = CASE WHEN :totalBytes > 0 THEN :totalBytes ELSE :bytesDownloaded END,
            media_store_uri = :mediaStoreUri,
            relative_path = :relativePath,
            error_message = NULL,
            completed_at = :completedAt,
            updated_at = :completedAt
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: Long,
        bytesDownloaded: Long,
        totalBytes: Long,
        mediaStoreUri: String,
        relativePath: String,
        completedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = :status,
            error_message = :errorMessage,
            updated_at = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun updateStatus(
        id: Long,
        status: DownloadStatus,
        errorMessage: String? = null,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query(
        """
        UPDATE downloads
        SET status = 'QUEUED',
            progress_percent = 0,
            bytes_downloaded = 0,
            error_message = NULL,
            wifi_only = :wifiOnly,
            work_id = :workId,
            updated_at = :updatedAt
        WHERE id = :id
        """
    )
    suspend fun resetForRetry(
        id: Long,
        wifiOnly: Boolean,
        workId: String?,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM downloads WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM downloads WHERE status IN ('CANCELLED', 'FAILED')")
    suspend fun deleteFinishedNonLibrary()
}
