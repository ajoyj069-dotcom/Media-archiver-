package com.example.mediaarchiver.data.source

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

enum class PythonDownloaderTool(val toolId: String, val displayName: String) {
    INSTALOADER("instaloader", "Instaloader"),
    GALLERY_DL("gallery-dl", "gallery-dl"),
    YT_DLP("yt-dlp", "yt-dlp")
}

@Serializable
private data class PythonDownloadManifest(val items: List<PythonDownloadItem>)

@Serializable
private data class PythonDownloadItem(
    val path: String,
    val relative_path: String,
    val name: String,
    val title: String,
    val mime_type: String,
    val type: String,
    val size_bytes: Long
)

@Singleton
class PythonDownloaderClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    private val executionMutex = Mutex()

    suspend fun downloadItems(
        sourceUrl: String,
        tool: PythonDownloaderTool
    ): List<MediaItem> = withContext(ioDispatcher) {
        executionMutex.withLock {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(context))
            }

            val downloadsRoot = File(context.filesDir, DOWNLOAD_DIRECTORY).canonicalFile
            val jobDirectory = File(downloadsRoot, "jobs/${UUID.randomUUID()}").canonicalFile
            val persistentDirectory = File(downloadsRoot, "persistent").canonicalFile
            jobDirectory.mkdirs()
            persistentDirectory.mkdirs()

            val response = Python.getInstance()
                .getModule("media_downloader")
                .callAttr(
                    "download",
                    sourceUrl.trim(),
                    tool.toolId,
                    jobDirectory.absolutePath,
                    persistentDirectory.absolutePath
                )
                .toJava(String::class.java)
            val manifest = try {
                json.decodeFromString<PythonDownloadManifest>(response)
            } catch (error: Exception) {
                throw IOException("The bundled downloader returned an invalid media list.", error)
            }
            val normalizedSource = MediaClassifier.normalizeHttpUrl(sourceUrl)
                ?: throw IllegalArgumentException("Enter a valid HTTP(S) source URL.")

            val items = manifest.items.map { entry ->
                val file = File(entry.path).canonicalFile
                val rootPath = downloadsRoot.path + File.separator
                if (!file.path.startsWith(rootPath) || !file.isFile) {
                    throw IOException("A downloader result was missing or outside app storage.")
                }
                val classified = MediaClassifier.classify(
                    pathOrUrl = entry.name,
                    mimeTypeHint = entry.mime_type,
                    typeHint = entry.type
                ) ?: throw IOException("The downloader returned an unsupported media file.")
                val prefix = if (classified.mediaType == MediaType.IMAGE) "photo" else "video"
                val fileName = MediaClassifier.deriveSafeFileName(
                    rawNameOrUrl = entry.name,
                    fallbackPrefix = "$prefix-${MediaClassifier.stableId(entry.relative_path).take(8)}",
                    extension = classified.extension
                )
                val stableId = MediaClassifier.stableId(
                    "${tool.toolId}:$normalizedSource:${entry.relative_path}"
                )
                MediaItem(
                    id = stableId,
                    title = entry.title.ifBlank { fileName.substringBeforeLast('.') },
                    fileName = fileName,
                    sourceUri = file.toURI().toString(),
                    mediaType = classified.mediaType,
                    mimeType = classified.mimeType,
                    sourceKind = SourceKind.LOCAL_FILE,
                    sizeBytes = entry.size_bytes.takeIf { it > 0L },
                    sourceLabel = "${tool.displayName} · on device",
                    stableSourceId = stableId
                )
            }.distinctBy { it.dedupKey }

            if (items.isEmpty()) throw IOException("The downloader returned no supported media files.")
            items
        }
    }

    private companion object {
        const val DOWNLOAD_DIRECTORY = "python-downloaders"
    }
}
