package com.example.mediaarchiver.data.source

import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.di.IoDispatcher
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Inspects authorized, public profile sharing links without scraping private HTML or bypassing
 * authentication walls. Supports:
 * - Mastodon / Fediverse public profiles via the official unauthenticated REST API
 * - RSS 2.0 / Atom XML media feeds and JSON Feed 1.1 / ArchiveManifest endpoints
 * - Public creator/portfolio profile pages via `<link rel="alternate">` feed autodiscovery
 *   and standard `<meta property="og:*">` tags
 */
@Singleton
class ProfileLinkAdapter @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher
) : MediaSourceAdapter {

    override val adapterName: String = "Profile Link"

    override fun canHandle(input: String): Boolean =
        ProfileLinkParsers.classifyProfileUrl(input) != null

    override suspend fun parse(input: String): SourceParseResult = withContext(ioDispatcher) {
        val inspection = ProfileLinkParsers.classifyProfileUrl(input)
            ?: return@withContext SourceParseResult.Error(
                "Enter a valid http:// or https:// public profile or feed link."
            )

        when (inspection.kind) {
            ProfileLinkKind.WALLED_SOCIAL_PLATFORM -> {
                SourceParseResult.Error(
                    "${inspection.label} profile links require login and block automated access. " +
                        "To stay compliant, export your own ${inspection.label} archive and use " +
                        "\"Pick ZIP or JSON\" below."
                )
            }
            ProfileLinkKind.FEDIVERSE_MASTODON -> {
                val ref = inspection.mastodonRef
                    ?: return@withContext SourceParseResult.Error("Invalid profile handle format.")
                fetchMastodonProfile(ref, inspection.normalizedUrl)
            }
            ProfileLinkKind.FEED_OR_MANIFEST -> {
                fetchFeedUrl(inspection.normalizedUrl, inspection.label)
            }
            ProfileLinkKind.PUBLIC_WEB_PROFILE -> {
                fetchPublicWebProfile(inspection.normalizedUrl, inspection.label)
            }
        }
    }

    private fun fetchMastodonProfile(
        ref: MastodonProfileRef,
        fallbackProfileUrl: String
    ): SourceParseResult {
        val lookup = fetchText(ref.lookupUrl, accept = "application/json")
        if (lookup != null) {
            val account = runCatching {
                json.decodeFromString(MastodonAccountDto.serializer(), lookup.body)
            }.getOrNull()
            if (account != null && account.id.isNotBlank()) {
                val label = account.displayName.takeIf { it.isNotBlank() }?.let {
                    "$it (${ref.displayHandle})"
                } ?: ref.displayHandle

                val statusesResponse = fetchText(
                    ref.statusesUrl(account.id, limit = MAX_PROFILE_ITEMS),
                    accept = "application/json"
                ) ?: return SourceParseResult.Error(
                    "Found profile $label, but its public media feed could not be reached."
                )

                return ProfileLinkParsers.parseMastodonStatusesJson(
                    json = json,
                    rawJson = statusesResponse.body,
                    sourceLabel = label
                )
            }
        }

        // Some non-Mastodon servers also use `/@handle` with RSS/Atom/OpenGraph metadata.
        return fetchPublicWebProfile(fallbackProfileUrl, ref.displayHandle)
    }

    private fun fetchFeedUrl(url: String, sourceLabel: String): SourceParseResult {
        val response = fetchText(
            url = url,
            accept = "application/feed+json, application/json, application/rss+xml, application/atom+xml, application/xml, text/xml"
        ) ?: return SourceParseResult.Error("Could not reach the feed or manifest at $sourceLabel.")

        val contentType = response.contentType.lowercase(Locale.ROOT)
        val trimmed = response.body.trimStart()

        return when {
            contentType.contains("json") || trimmed.startsWith("{") || trimmed.startsWith("[") -> {
                ProfileLinkParsers.parseJsonFeedOrManifest(json, response.body, sourceLabel)
            }
            contentType.contains("xml") || trimmed.startsWith("<") -> {
                ProfileLinkParsers.parseRssOrAtomXml(response.body, url, sourceLabel)
            }
            else -> {
                SourceParseResult.Error("The link at $sourceLabel did not return a JSON or RSS/Atom feed.")
            }
        }
    }

    private fun fetchPublicWebProfile(url: String, sourceLabel: String): SourceParseResult {
        val response = fetchText(
            url = url,
            accept = "text/html, application/xhtml+xml, application/rss+xml, application/atom+xml, application/json"
        ) ?: return SourceParseResult.Error("Could not reach $sourceLabel. Check the link and try again.")

        val contentType = response.contentType.lowercase(Locale.ROOT)
        val trimmed = response.body.trimStart()

        // If the server responds directly with a feed or manifest, parse it directly.
        if (contentType.contains("json") || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            return ProfileLinkParsers.parseJsonFeedOrManifest(json, response.body, sourceLabel)
        }
        if (contentType.contains("rss") || contentType.contains("atom") ||
            (contentType.contains("xml") && !contentType.contains("html"))
        ) {
            return ProfileLinkParsers.parseRssOrAtomXml(response.body, url, sourceLabel)
        }

        val discovery = ProfileLinkParsers.discoverFeedUrlsAndOpenGraph(
            html = response.body,
            baseUrl = url,
            sourceLabel = sourceLabel
        )

        // Prefer discovered official alternate feeds (RSS / Atom / JSON Feed) over single OG tags
        val collectedFromFeeds = mutableListOf<MediaItem>()
        val seenKeys = mutableSetOf<String>()
        var totalSkipped = 0
        var resolvedSummary: String? = null

        for (feedUrl in discovery.feedUrls.take(MAX_DISCOVERED_FEEDS)) {
            val feedResult = fetchFeedUrl(feedUrl, discovery.pageTitle ?: sourceLabel)
            if (feedResult is SourceParseResult.Success) {
                for (item in feedResult.items) {
                    if (seenKeys.add(item.dedupKey)) collectedFromFeeds += item else totalSkipped++
                }
                totalSkipped += feedResult.skippedCount
                if (resolvedSummary == null) resolvedSummary = feedResult.sourceSummary
            }
        }

        if (collectedFromFeeds.isNotEmpty()) {
            return SourceParseResult.Success(
                items = collectedFromFeeds,
                sourceSummary = if (discovery.feedUrls.size > 1 && collectedFromFeeds.isNotEmpty()) {
                    "Found ${collectedFromFeeds.size} media item(s) from ${discovery.pageTitle ?: sourceLabel}"
                } else {
                    resolvedSummary ?: "Found ${collectedFromFeeds.size} media item(s)"
                },
                skippedCount = totalSkipped
            )
        }

        // Fall back to standard public OpenGraph image/video meta tags
        if (discovery.mediaItems.isNotEmpty()) {
            val label = discovery.pageTitle ?: sourceLabel
            return SourceParseResult.Success(
                items = discovery.mediaItems,
                sourceSummary = "Found ${discovery.mediaItems.size} public preview item(s) on $label"
            )
        }

        return SourceParseResult.Error(
            "No public RSS/JSON feed or OpenGraph media metadata found on $sourceLabel. " +
                "For private or app-only profiles, export an archive and import the ZIP or JSON."
        )
    }

    private fun fetchText(url: String, accept: String): TextResponse? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", accept)
                .header("User-Agent", USER_AGENT)
                .build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val body = response.body ?: return null
                val bytes = readBounded(body.byteStream(), MAX_RESPONSE_BYTES)
                TextResponse(
                    body = bytes.toString(Charsets.UTF_8),
                    contentType = response.header("Content-Type").orEmpty()
                )
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun readBounded(inputStream: java.io.InputStream, maxBytes: Int): ByteArray {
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

    private data class TextResponse(
        val body: String,
        val contentType: String
    )

    private companion object {
        const val MAX_RESPONSE_BYTES = 1 * 1024 * 1024 // 1 MB metadata cap
        const val MAX_PROFILE_ITEMS = 40
        const val MAX_DISCOVERED_FEEDS = 2
        const val USER_AGENT = "MediaArchiver/1.0 (+Android; Authorized Public Feed Reader)"
    }
}
