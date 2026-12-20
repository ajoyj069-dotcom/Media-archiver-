package com.example.mediaarchiver.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Single-click batch download limits enforced when enqueueing photos and videos.
 * A value of `0` represents unlimited.
 */
data class BatchLimits(
    val maxPhotos: Int = DEFAULT_MAX_PHOTOS,
    val maxVideos: Int = DEFAULT_MAX_VIDEOS
) {
    fun formatSummary(): String {
        val photos = if (maxPhotos <= 0) "All" else maxPhotos.toString()
        val videos = if (maxVideos <= 0) "All" else maxVideos.toString()
        return "$photos photos · $videos videos"
    }

    fun formatCompact(): String {
        val photos = if (maxPhotos <= 0) "∞" else maxPhotos.toString()
        val videos = if (maxVideos <= 0) "∞" else maxVideos.toString()
        return "${photos}P · ${videos}V"
    }

    companion object {
        const val DEFAULT_MAX_PHOTOS = 25
        const val DEFAULT_MAX_VIDEOS = 10
        const val MAX_ALLOWED_LIMIT = 500
    }
}

private val Context.archiverDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "media_archiver_prefs"
)

@Singleton
class ArchiverPreferences @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val wifiOnlyKey = booleanPreferencesKey("wifi_only_default")
    private val maxPhotosKey = intPreferencesKey("max_photos_per_batch")
    private val maxVideosKey = intPreferencesKey("max_videos_per_batch")

    val wifiOnlyFlow: Flow<Boolean> = context.archiverDataStore.data.map { prefs ->
        prefs[wifiOnlyKey] ?: true
    }

    val batchLimitsFlow: Flow<BatchLimits> = context.archiverDataStore.data.map { prefs ->
        BatchLimits(
            maxPhotos = (prefs[maxPhotosKey] ?: BatchLimits.DEFAULT_MAX_PHOTOS)
                .coerceIn(0, BatchLimits.MAX_ALLOWED_LIMIT),
            maxVideos = (prefs[maxVideosKey] ?: BatchLimits.DEFAULT_MAX_VIDEOS)
                .coerceIn(0, BatchLimits.MAX_ALLOWED_LIMIT)
        )
    }

    suspend fun setWifiOnly(enabled: Boolean) {
        context.archiverDataStore.edit { prefs ->
            prefs[wifiOnlyKey] = enabled
        }
    }

    suspend fun setMaxPhotos(limit: Int) {
        context.archiverDataStore.edit { prefs ->
            prefs[maxPhotosKey] = limit.coerceIn(0, BatchLimits.MAX_ALLOWED_LIMIT)
        }
    }

    suspend fun setMaxVideos(limit: Int) {
        context.archiverDataStore.edit { prefs ->
            prefs[maxVideosKey] = limit.coerceIn(0, BatchLimits.MAX_ALLOWED_LIMIT)
        }
    }
}
