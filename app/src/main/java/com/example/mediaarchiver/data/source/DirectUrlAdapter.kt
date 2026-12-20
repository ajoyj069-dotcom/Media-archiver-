package com.example.mediaarchiver.data.source

import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Parses a single direct, authorized HTTP/HTTPS media link (or shared text containing one).
 * Performs a lightweight HEAD probe when reachable to capture MIME type and Content-Length,
 * falling back cleanly to URL extension classification when servers disallow HEAD.
 */
@Singleton
class DirectUrlAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : MediaSourceAdapter {

    override val adapterName: String = "Direct URL"

    override fun canHandle(input: String): Boolean {
        val candidate = MediaClassifier.extractFirstHttpUrl(input) ?: input.trim()
        return MediaClassifier.normalizeHttpUrl(candidate) != null
    }

    override suspend fun parse(input: String): SourceParseResult = withContext(ioDispatcher) {
        val extracted = MediaClassifier.extractFirstHttpUrl(input) ?: input.trim()
        val normalizedUrl = MediaClassifier.normalizeHttpUrl(extracted)
            ?: return@withContext SourceParseResult.Error(
                "Enter a valid http:// or https:// direct media link."
            )

        val headProbe = probeRemoteHeaders(normalizedUrl)
        val classified = MediaClassifier.classify(
            pathOrUrl = normalizedUrl,
            mimeTypeHint = headProbe.contentType
        ) ?: return@withContext SourceParseResult.Error(
            "This link does not point to a recognized image or video file. " +
                "Only direct authorized media URLs (e.g., .jpg, .png, .webp, .mp4, .mov) are supported."
        )

        val fallbackPrefix = if (classified.mediaType == MediaType.IMAGE) "photo" else "video"
        val fileName = MediaClassifier.deriveSafeFileName(
            rawNameOrUrl = headProbe.suggestedFileName ?: normalizedUrl,
            fallbackPrefix = "${fallbackPrefix}_${MediaClassifier.stableId(normalizedUrl).take(8)}",
            extension = classified.extension
        )

        val item = MediaItem(
            id = MediaClassifier.stableId("url:$normalizedUrl"),
            title = fileName.substringBeforeLast('.').replace('_', ' '),
            fileName = fileName,
            sourceUri = normalizedUrl,
            mediaType = classified.mediaType,
            mimeType = classified.mimeType,
            sourceKind = SourceKind.DIRECT_URL,
            thumbnailUrl = if (classified.mediaType == MediaType.IMAGE) normalizedUrl else null,
            sizeBytes = headProbe.contentLength,
            sourceLabel = adapterName
        )

        SourceParseResult.Success(
            items = listOf(item),
            sourceSummary = if (classified.mediaType == MediaType.IMAGE) {
                "1 image ready to queue"
            } else {
                "1 video ready to queue"
            }
        )
    }

    private fun probeRemoteHeaders(url: String): HeadProbeResult {
        return try {
            val request = Request.Builder()
                .url(url)
                .head()
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return HeadProbeResult()
                val contentType = response.header("Content-Type")
                val contentLength = response.header("Content-Length")
                    ?.toLongOrNull()
                    ?.takeIf { it > 0L }
                val contentDisposition = response.header("Content-Disposition")
                val dispositionName = parseFileNameFromDisposition(contentDisposition)
                HeadProbeResult(
                    contentType = contentType,
                    contentLength = contentLength,
                    suggestedFileName = dispositionName
                )
            }
        } catch (_: Exception) {
            HeadProbeResult()
        }
    }

    private fun parseFileNameFromDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""filename\*?=(?:UTF-8'')?"?([^";\r\n]+)"?""", RegexOption.IGNORE_CASE)
            .find(header)
        return match?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private data class HeadProbeResult(
        val contentType: String? = null,
        val contentLength: Long? = null,
        val suggestedFileName: String? = null
    )
}
