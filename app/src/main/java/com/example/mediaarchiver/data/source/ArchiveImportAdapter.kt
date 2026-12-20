package com.example.mediaarchiver.data.source

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.example.mediaarchiver.data.model.ArchiveManifest
import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Imports user-selected local ZIP archives or JSON media manifests obtained via Android SAF
 * (`ActivityResultContracts.OpenDocument`).
 *
 * - For `.json` manifests, parses [ArchiveManifest] using `kotlinx.serialization`.
 * - For `.zip` archives, enumerates safe media entries via [ZipInputStream] (with Zip Slip guards)
 *   and also parses any embedded `.json` manifest referencing authorized URLs.
 */
@Singleton
class ArchiveImportAdapter @Inject constructor(
    private val contentResolver: ContentResolver,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : MediaSourceAdapter {

    override val adapterName: String = "Archive Import"

    override fun canHandle(input: String): Boolean {
        val lower = input.trim().lowercase(Locale.ROOT)
        return lower.startsWith("content://") || lower.endsWith(".zip") || lower.endsWith(".json")
    }

    override suspend fun parse(input: String): SourceParseResult = withContext(ioDispatcher) {
        val uri = runCatching { Uri.parse(input.trim()) }.getOrNull()
            ?: return@withContext SourceParseResult.Error("Invalid archive URI.")

        val displayName = queryDisplayName(uri) ?: uri.lastPathSegment.orEmpty()
        val mimeType = contentResolver.getType(uri)?.lowercase(Locale.ROOT).orEmpty()

        val isZip = mimeType.contains("zip") || displayName.lowercase(Locale.ROOT).endsWith(".zip")
        val isJson = mimeType.contains("json") || displayName.lowercase(Locale.ROOT).endsWith(".json")

        try {
            val stream = contentResolver.openInputStream(uri)
                ?: return@withContext SourceParseResult.Error("Could not open the selected file.")
            stream.use { inputStream ->
                when {
                    isJson -> parseJsonStream(
                        inputStream = inputStream,
                        sourceLabel = displayName.ifBlank { "JSON Manifest" }
                    )
                    isZip -> parseZipStream(
                        inputStream = inputStream,
                        archiveUri = uri.toString(),
                        archiveDisplayName = displayName.ifBlank { "ZIP Archive" }
                    )
                    else -> {
                        // Peek as JSON first if MIME is generic application/octet-stream or text/plain
                        val bytes = readBoundedBytes(inputStream, MAX_MANIFEST_BYTES)
                        val asText = bytes.toString(Charsets.UTF_8).trimStart()
                        if (asText.startsWith("{") || asText.startsWith("[")) {
                            parseJsonText(asText, displayName.ifBlank { "JSON Manifest" })
                        } else {
                            SourceParseResult.Error(
                                "Unsupported file type. Select a .zip archive or .json manifest."
                            )
                        }
                    }
                }
            }
        } catch (se: SecurityException) {
            SourceParseResult.Error("Permission to read the selected archive expired. Please pick it again.")
        } catch (e: Exception) {
            SourceParseResult.Error("Failed to read archive: ${e.message ?: "unknown format error"}")
        }
    }

    internal fun parseJsonText(rawJson: String, sourceLabel: String): SourceParseResult =
        parseJsonText(json, rawJson, sourceLabel)

    internal fun parseZipStream(
        inputStream: InputStream,
        archiveUri: String,
        archiveDisplayName: String
    ): SourceParseResult = parseZipStream(json, inputStream, archiveUri, archiveDisplayName)

    private fun parseJsonStream(inputStream: InputStream, sourceLabel: String): SourceParseResult {
        val raw = readBoundedBytes(inputStream, MAX_MANIFEST_BYTES).toString(Charsets.UTF_8)
        return parseJsonText(json, raw, sourceLabel)
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    internal companion object {
        const val ZIP_BUFFER_SIZE = 16 * 1024
        const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024 // 2 MB cap guards against zip bombs on JSON entries
        const val MAX_ZIP_ENTRIES = 2_000

        fun parseJsonText(
            json: Json,
            rawJson: String,
            sourceLabel: String
        ): SourceParseResult {
            val manifest = runCatching {
                json.decodeFromString(ArchiveManifest.serializer(), rawJson)
            }.getOrElse { ex ->
                return SourceParseResult.Error("Invalid JSON manifest: ${ex.message ?: "parse error"}")
            }

            val items = mutableListOf<MediaItem>()
            val seenKeys = mutableSetOf<String>()
            var skipped = 0

            val resolvedLabel = manifest.source.ifBlank { sourceLabel }
            for (entry in manifest.items) {
                val rawUrl = entry.url?.trim().orEmpty()
                val normalizedUrl = MediaClassifier.normalizeHttpUrl(rawUrl)
                if (normalizedUrl == null) {
                    skipped++
                    continue
                }

                val classified = MediaClassifier.classify(
                    pathOrUrl = entry.fileName ?: entry.path ?: normalizedUrl,
                    mimeTypeHint = entry.mimeType,
                    typeHint = entry.type
                )
                if (classified == null) {
                    skipped++
                    continue
                }

                val fallbackPrefix = if (classified.mediaType == MediaType.IMAGE) "photo" else "video"
                val fileName = MediaClassifier.deriveSafeFileName(
                    rawNameOrUrl = entry.fileName ?: normalizedUrl,
                    fallbackPrefix = "${fallbackPrefix}_${MediaClassifier.stableId(normalizedUrl).take(8)}",
                    extension = classified.extension
                )

                val item = MediaItem(
                    id = MediaClassifier.stableId("url:$normalizedUrl"),
                    title = entry.title?.takeIf { it.isNotBlank() }
                        ?: fileName.substringBeforeLast('.').replace('_', ' '),
                    fileName = fileName,
                    sourceUri = normalizedUrl,
                    mediaType = classified.mediaType,
                    mimeType = classified.mimeType,
                    sourceKind = SourceKind.DIRECT_URL,
                    thumbnailUrl = entry.thumbnailUrl?.let(MediaClassifier::normalizeHttpUrl)
                        ?: if (classified.mediaType == MediaType.IMAGE) normalizedUrl else null,
                    sizeBytes = entry.sizeBytes?.takeIf { it > 0L },
                    sourceLabel = resolvedLabel
                )

                if (seenKeys.add(item.dedupKey)) {
                    items += item
                } else {
                    skipped++
                }
            }

            return if (items.isEmpty()) {
                SourceParseResult.Error(
                    "No valid authorized image or video URLs found in $resolvedLabel."
                )
            } else {
                SourceParseResult.Success(
                    items = items,
                    sourceSummary = "Parsed ${items.size} item(s) from $resolvedLabel",
                    skippedCount = skipped
                )
            }
        }

        fun parseZipStream(
            json: Json,
            inputStream: InputStream,
            archiveUri: String,
            archiveDisplayName: String
        ): SourceParseResult {
            val items = mutableListOf<MediaItem>()
            val seenKeys = mutableSetOf<String>()
            var skipped = 0
            var entriesVisited = 0

            ZipInputStream(inputStream.buffered(ZIP_BUFFER_SIZE)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null && entriesVisited < MAX_ZIP_ENTRIES) {
                    entriesVisited++
                    val entryName = entry.name
                    if (!entry.isDirectory) {
                        if (!MediaClassifier.isSafeArchiveMediaPath(entryName)) {
                            skipped++
                        } else if (entryName.lowercase(Locale.ROOT).endsWith(".json")) {
                            val jsonText = readBoundedBytes(zis, MAX_MANIFEST_BYTES)
                                .toString(Charsets.UTF_8)
                            val nested = parseJsonText(json, jsonText, archiveDisplayName)
                            if (nested is SourceParseResult.Success) {
                                nested.items.forEach { item ->
                                    if (seenKeys.add(item.dedupKey)) items += item else skipped++
                                }
                                skipped += nested.skippedCount
                            }
                        } else {
                            val classified = MediaClassifier.classify(entryName)
                            if (classified == null) {
                                skipped++
                            } else {
                                val fallbackPrefix =
                                    if (classified.mediaType == MediaType.IMAGE) "photo" else "video"
                                val fileName = MediaClassifier.deriveSafeFileName(
                                    rawNameOrUrl = entryName,
                                    fallbackPrefix = "${fallbackPrefix}_${entriesVisited}",
                                    extension = classified.extension
                                )
                                val sizeBytes = entry.size.takeIf { it > 0L }
                                val item = MediaItem(
                                    id = MediaClassifier.stableId("zip:$archiveUri#$entryName"),
                                    title = fileName.substringBeforeLast('.').replace('_', ' '),
                                    fileName = fileName,
                                    sourceUri = archiveUri,
                                    mediaType = classified.mediaType,
                                    mimeType = classified.mimeType,
                                    sourceKind = SourceKind.ZIP_ENTRY,
                                    archiveEntryPath = entryName,
                                    thumbnailUrl = null,
                                    sizeBytes = sizeBytes,
                                    sourceLabel = archiveDisplayName
                                )
                                if (seenKeys.add(item.dedupKey)) {
                                    items += item
                                } else {
                                    skipped++
                                }
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            return if (items.isEmpty()) {
                SourceParseResult.Error(
                    "No supported photos, videos, or media manifests found inside $archiveDisplayName."
                )
            } else {
                SourceParseResult.Success(
                    items = items,
                    sourceSummary = "Found ${items.size} item(s) in $archiveDisplayName",
                    skippedCount = skipped
                )
            }
        }

        private fun readBoundedBytes(inputStream: InputStream, maxBytes: Int): ByteArray {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (total < maxBytes) {
                val read = inputStream.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                if (read <= 0) break
                output.write(buffer, 0, read)
                total += read
            }
            return output.toByteArray()
        }
    }
}
