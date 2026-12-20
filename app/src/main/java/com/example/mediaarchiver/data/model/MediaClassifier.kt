package com.example.mediaarchiver.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.net.URI
import java.security.MessageDigest
import java.util.Locale

/**
 * Optional JSON manifest schema accepted directly or inside a local ZIP export.
 *
 * Example:
 * ```json
 * {
 *   "source": "My Photo Export",
 *   "items": [
 *     { "url": "https://example.org/photo.jpg", "title": "Sunset", "type": "image" }
 *   ]
 * }
 * ```
 */
@Serializable
data class ArchiveManifest(
    val source: String = "Imported Manifest",
    val items: List<ArchiveManifestEntry> = emptyList()
)

@Serializable
data class ArchiveManifestEntry(
    val url: String? = null,
    val path: String? = null,
    val title: String? = null,
    @SerialName("file_name")
    val fileName: String? = null,
    @SerialName("mime_type")
    val mimeType: String? = null,
    val type: String? = null,
    @SerialName("thumbnail_url")
    val thumbnailUrl: String? = null,
    @SerialName("size_bytes")
    val sizeBytes: Long? = null
)

data class ClassifiedMedia(
    val mediaType: MediaType,
    val mimeType: String,
    val extension: String
)

/**
 * Pure-Kotlin classifier and validator for direct URLs, filenames, MIME types,
 * and archive entry paths (including Zip Slip path-traversal protection).
 */
object MediaClassifier {

    private val imageExtensions: Map<String, String> = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "gif" to "image/gif",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "avif" to "image/avif",
        "bmp" to "image/bmp"
    )

    private val videoExtensions: Map<String, String> = mapOf(
        "mp4" to "video/mp4",
        "mov" to "video/quicktime",
        "webm" to "video/webm",
        "mkv" to "video/x-matroska",
        "m4v" to "video/x-m4v",
        "3gp" to "video/3gpp",
        "avi" to "video/x-msvideo"
    )

    private val urlRegex = Regex("""https?://[^\s<>"'\)\]]+""", RegexOption.IGNORE_CASE)

    private val unsafeFileNameChars = Regex("""[^A-Za-z0-9._\-]""")

    /**
     * Extracts the first HTTP(S) URL from arbitrary shared text (such as ACTION_SEND payloads).
     */
    fun extractFirstHttpUrl(rawText: String): String? {
        val candidate = urlRegex.find(rawText)?.value ?: return null
        return candidate.trimEnd('.', ',', ';', ':', '!', '?')
    }

    /**
     * Validates that [rawUrl] is an absolute HTTP or HTTPS URL with a non-blank host.
     */
    fun normalizeHttpUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val uri = URI(trimmed)
            val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: return null
            if (scheme != "http" && scheme != "https") return null
            if (uri.host.isNullOrBlank()) return null
            uri.toString()
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Classifies a media file or URL by optional explicit MIME type, optional type hint,
     * and file extension. Returns null if the asset is not a recognized image or video.
     */
    fun classify(
        pathOrUrl: String,
        mimeTypeHint: String? = null,
        typeHint: String? = null
    ): ClassifiedMedia? {
        val cleanMime = mimeTypeHint
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }

        if (cleanMime != null) {
            when {
                cleanMime.startsWith("image/") -> {
                    val ext = extensionForMime(cleanMime) ?: extractExtension(pathOrUrl) ?: "jpg"
                    return ClassifiedMedia(MediaType.IMAGE, cleanMime, ext)
                }
                cleanMime.startsWith("video/") -> {
                    val ext = extensionForMime(cleanMime) ?: extractExtension(pathOrUrl) ?: "mp4"
                    return ClassifiedMedia(MediaType.VIDEO, cleanMime, ext)
                }
            }
        }

        val ext = extractExtension(pathOrUrl)
        if (ext != null) {
            imageExtensions[ext]?.let { mime ->
                return ClassifiedMedia(MediaType.IMAGE, mime, ext)
            }
            videoExtensions[ext]?.let { mime ->
                return ClassifiedMedia(MediaType.VIDEO, mime, ext)
            }
        }

        return when (typeHint?.trim()?.lowercase(Locale.ROOT)) {
            "image", "photo", "picture" -> ClassifiedMedia(MediaType.IMAGE, "image/jpeg", "jpg")
            "video", "movie", "clip" -> ClassifiedMedia(MediaType.VIDEO, "video/mp4", "mp4")
            else -> null
        }
    }

    /**
     * Extracts a lowercase extension from a URL or file path, stripping query/fragment parts.
     */
    fun extractExtension(pathOrUrl: String): String? {
        val withoutQuery = pathOrUrl
            .substringBefore('#')
            .substringBefore('?')
        val lastSegment = withoutQuery.substringAfterLast('/').substringAfterLast('\\')
        val dotIndex = lastSegment.lastIndexOf('.')
        if (dotIndex <= 0 || dotIndex == lastSegment.lastIndex) return null
        return lastSegment.substring(dotIndex + 1).lowercase(Locale.ROOT)
            .takeIf { it.length in 2..5 && it.all(Char::isLetterOrDigit) }
    }

    /**
     * Derives a safe display/storage file name from a URL or archive entry path.
     */
    fun deriveSafeFileName(
        rawNameOrUrl: String,
        fallbackPrefix: String,
        extension: String
    ): String {
        val withoutQuery = rawNameOrUrl.substringBefore('#').substringBefore('?')
        val segment = withoutQuery.substringAfterLast('/').substringAfterLast('\\').trim()
        val sanitized = sanitizeFileName(segment)
        return when {
            sanitized.isBlank() || sanitized == "." || sanitized == ".." -> {
                "$fallbackPrefix.${extension.lowercase(Locale.ROOT)}"
            }
            extractExtension(sanitized) == null -> {
                "${sanitized.trimEnd('.')}.${extension.lowercase(Locale.ROOT)}"
            }
            else -> sanitized
        }
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(unsafeFileNameChars, "_")
            .replace(Regex("_+"), "_")
            .trim('_', ' ')
        return if (cleaned.length > 100) {
            val ext = extractExtension(cleaned)
            if (ext != null) {
                "${cleaned.take(94)}.$ext"
            } else {
                cleaned.take(100)
            }
        } else {
            cleaned
        }
    }

    /**
     * Rejects empty paths, absolute paths, drive prefixes, and `..` traversal segments (Zip Slip)
     * as well as macOS resource-fork metadata entries.
     */
    fun isSafeArchiveMediaPath(entryName: String): Boolean {
        if (entryName.isBlank() || entryName.endsWith("/")) return false
        val normalized = entryName.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains('\u0000')) return false
        if (Regex("^[A-Za-z]:").containsMatchIn(normalized)) return false
        val segments = normalized.split('/')
        if (segments.any { it == ".." || it.isEmpty() && normalized.contains("//") }) return false
        if (segments.any { it.equals("__MACOSX", ignoreCase = true) }) return false
        val fileName = segments.last()
        if (fileName.startsWith("._") || fileName.equals(".DS_Store", ignoreCase = true)) return false
        return true
    }

    /**
     * Deterministic SHA-256 hex digest (first 24 chars) used to create stable item IDs.
     */
    fun stableId(seed: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun extensionForMime(mime: String): String? =
        imageExtensions.entries.firstOrNull { it.value == mime }?.key
            ?: videoExtensions.entries.firstOrNull { it.value == mime }?.key
}
