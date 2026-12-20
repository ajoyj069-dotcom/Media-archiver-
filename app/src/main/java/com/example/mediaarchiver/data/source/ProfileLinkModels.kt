package com.example.mediaarchiver.data.source

import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.net.URI
import java.util.Locale
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

enum class ProfileLinkKind {
    FEDIVERSE_MASTODON,
    FEED_OR_MANIFEST,
    PUBLIC_WEB_PROFILE,
    WALLED_SOCIAL_PLATFORM
}

data class MastodonProfileRef(
    val scheme: String,
    val host: String,
    val handle: String
) {
    val displayHandle: String get() = "@$handle@$host"

    val lookupUrl: String
        get() = "$scheme://$host/api/v1/accounts/lookup?acct=$handle"

    fun statusesUrl(accountId: String, limit: Int = 40): String =
        "$scheme://$host/api/v1/accounts/$accountId/statuses?only_media=true&exclude_reblogs=true&limit=$limit"
}

data class ProfileLinkInspection(
    val kind: ProfileLinkKind,
    val normalizedUrl: String,
    val host: String,
    val label: String,
    val mastodonRef: MastodonProfileRef? = null
)

data class HtmlDiscoveryResult(
    val feedUrls: List<String>,
    val mediaItems: List<MediaItem>,
    val pageTitle: String?
)

@Serializable
data class MastodonAccountDto(
    val id: String,
    val username: String = "",
    val acct: String = "",
    @SerialName("display_name")
    val displayName: String = ""
)

@Serializable
data class MastodonStatusDto(
    val id: String = "",
    val content: String = "",
    @SerialName("media_attachments")
    val mediaAttachments: List<MastodonAttachmentDto> = emptyList()
)

@Serializable
data class MastodonAttachmentDto(
    val id: String = "",
    val type: String = "",
    val url: String? = null,
    @SerialName("preview_url")
    val previewUrl: String? = null,
    val description: String? = null
)

@Serializable
data class JsonFeedDto(
    val title: String? = null,
    val items: List<JsonFeedItemDto> = emptyList()
)

@Serializable
data class JsonFeedItemDto(
    val id: String? = null,
    val title: String? = null,
    val url: String? = null,
    val image: String? = null,
    val attachments: List<JsonFeedAttachmentDto> = emptyList()
)

@Serializable
data class JsonFeedAttachmentDto(
    val url: String? = null,
    @SerialName("mime_type")
    val mimeType: String? = null,
    val title: String? = null,
    @SerialName("size_in_bytes")
    val sizeInBytes: Long? = null
)

/**
 * Pure-Kotlin parsers for open, authorized profile sharing links:
 * - Mastodon / Fediverse public profiles (`@user` / `/users/user`) via official unauthenticated API
 * - RSS 2.0 & Atom XML feeds (`<enclosure>`, `<media:content>`, `<media:thumbnail>`)
 * - JSON Feed 1.1 (`items[].attachments`) and [com.example.mediaarchiver.data.model.ArchiveManifest]
 * - Public web profile HTML `<link rel="alternate">` feeds & `<meta property="og:*">` tags
 *
 * Explicitly flags closed/auth-walled social networks so the app never scrapes or bypasses auth walls.
 */
object ProfileLinkParsers {

    private val walledHosts: Map<String, String> = mapOf(
        "instagram.com" to "Instagram",
        "tiktok.com" to "TikTok",
        "x.com" to "X",
        "twitter.com" to "X (Twitter)",
        "facebook.com" to "Facebook",
        "fb.com" to "Facebook",
        "threads.net" to "Threads",
        "linkedin.com" to "LinkedIn",
        "snapchat.com" to "Snapchat",
        "pinterest.com" to "Pinterest",
        "pin.it" to "Pinterest"
    )

    private val mastodonAtPathRegex = Regex("""^/@([A-Za-z0-9_.\-]+)(?:/.*)?$""")
    private val mastodonUsersPathRegex = Regex("""^/users/([A-Za-z0-9_.\-]+)(?:/.*)?$""")

    private val linkTagRegex = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val metaTagRegex = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
    private val titleTagRegex = Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
    private val attrRegex = Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'=<>`]+))""")

    private val htmlTagStripRegex = Regex("""<[^>]+>""")

    fun classifyProfileUrl(rawUrl: String): ProfileLinkInspection? {
        val extracted = MediaClassifier.extractFirstHttpUrl(rawUrl) ?: rawUrl.trim()
        val normalized = MediaClassifier.normalizeHttpUrl(extracted) ?: return null
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return null
        val rawHost = uri.host?.lowercase(Locale.ROOT) ?: return null
        val host = rawHost.removePrefix("www.")
        val scheme = uri.scheme?.lowercase(Locale.ROOT) ?: "https"
        val path = uri.path.orEmpty()

        // 1. Flag known closed/auth-walled social networks transparently
        val matchedWalled = walledHosts.entries.firstOrNull { (domain, _) ->
            host == domain || host.endsWith(".$domain")
        }
        if (matchedWalled != null) {
            return ProfileLinkInspection(
                kind = ProfileLinkKind.WALLED_SOCIAL_PLATFORM,
                normalizedUrl = normalized,
                host = host,
                label = matchedWalled.value
            )
        }

        // 2. Direct RSS / Atom / JSON feed or manifest profile URLs
        val lowerPath = path.lowercase(Locale.ROOT)
        if (lowerPath.endsWith(".rss") ||
            lowerPath.endsWith(".xml") ||
            lowerPath.endsWith(".atom") ||
            lowerPath.endsWith(".json") ||
            lowerPath.contains("/feed")
        ) {
            return ProfileLinkInspection(
                kind = ProfileLinkKind.FEED_OR_MANIFEST,
                normalizedUrl = normalized,
                host = host,
                label = host
            )
        }

        // 3. Fediverse / Mastodon-style profile URL (`https://instance/@handle` or `/users/handle`)
        val handle = mastodonAtPathRegex.find(path)?.groupValues?.getOrNull(1)
            ?: mastodonUsersPathRegex.find(path)?.groupValues?.getOrNull(1)
        if (handle != null) {
            val ref = MastodonProfileRef(scheme = scheme, host = rawHost, handle = handle)
            return ProfileLinkInspection(
                kind = ProfileLinkKind.FEDIVERSE_MASTODON,
                normalizedUrl = normalized,
                host = host,
                label = ref.displayHandle,
                mastodonRef = ref
            )
        }

        // 4. Generic public creator/portfolio web profile page
        return ProfileLinkInspection(
            kind = ProfileLinkKind.PUBLIC_WEB_PROFILE,
            normalizedUrl = normalized,
            host = host,
            label = host
        )
    }

    fun parseMastodonStatusesJson(
        json: Json,
        rawJson: String,
        sourceLabel: String
    ): SourceParseResult {
        val statuses = runCatching {
            json.decodeFromString<List<MastodonStatusDto>>(rawJson)
        }.getOrElse { ex ->
            return SourceParseResult.Error("Unable to read profile media feed: ${ex.message ?: "parse error"}")
        }

        val items = mutableListOf<MediaItem>()
        val seenKeys = mutableSetOf<String>()
        var skipped = 0

        for (status in statuses) {
            val cleanPostTitle = status.content
                .replace(htmlTagStripRegex, " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(48)

            for (att in status.mediaAttachments) {
                val typeHint = when (att.type.lowercase(Locale.ROOT)) {
                    "image" -> "image"
                    "video", "gifv" -> "video"
                    else -> null
                }
                val normalizedUrl = att.url?.let(MediaClassifier::normalizeHttpUrl)
                if (typeHint == null || normalizedUrl == null) {
                    skipped++
                    continue
                }

                val classified = MediaClassifier.classify(
                    pathOrUrl = normalizedUrl,
                    typeHint = typeHint
                ) ?: run {
                    skipped++
                    continue
                }

                val prefix = if (classified.mediaType == MediaType.IMAGE) "photo" else "video"
                val fileName = MediaClassifier.deriveSafeFileName(
                    rawNameOrUrl = normalizedUrl,
                    fallbackPrefix = "${prefix}_${att.id.ifBlank { MediaClassifier.stableId(normalizedUrl).take(8) }}",
                    extension = classified.extension
                )
                val title = att.description?.takeIf { it.isNotBlank() }?.take(48)
                    ?: cleanPostTitle.takeIf { it.isNotBlank() }
                    ?: fileName.substringBeforeLast('.').replace('_', ' ')

                val item = MediaItem(
                    id = MediaClassifier.stableId("url:$normalizedUrl"),
                    title = title,
                    fileName = fileName,
                    sourceUri = normalizedUrl,
                    mediaType = classified.mediaType,
                    mimeType = classified.mimeType,
                    sourceKind = SourceKind.DIRECT_URL,
                    thumbnailUrl = att.previewUrl?.let(MediaClassifier::normalizeHttpUrl)
                        ?: if (classified.mediaType == MediaType.IMAGE) normalizedUrl else null,
                    sourceLabel = sourceLabel
                )
                if (seenKeys.add(item.dedupKey)) {
                    items += item
                } else {
                    skipped++
                }
            }
        }

        return if (items.isEmpty()) {
            SourceParseResult.Error("No public photo or video attachments were found on $sourceLabel.")
        } else {
            SourceParseResult.Success(
                items = items,
                sourceSummary = "Found ${items.size} media item(s) on $sourceLabel",
                skippedCount = skipped
            )
        }
    }

    fun parseJsonFeedOrManifest(
        json: Json,
        rawJson: String,
        sourceLabel: String
    ): SourceParseResult {
        // First try Media Archiver's native ArchiveManifest schema when `url` entries exist
        if (rawJson.contains("\"url\"") && !rawJson.contains("\"attachments\"")) {
            val manifestResult = ArchiveImportAdapter.parseJsonText(json, rawJson, sourceLabel)
            if (manifestResult is SourceParseResult.Success) return manifestResult
        }

        // Otherwise try JSON Feed 1.1 (`items[].attachments` / `items[].image`)
        val feed = runCatching {
            json.decodeFromString(JsonFeedDto.serializer(), rawJson)
        }.getOrNull()

        if (feed != null && feed.items.isNotEmpty()) {
            val items = mutableListOf<MediaItem>()
            val seenKeys = mutableSetOf<String>()
            var skipped = 0
            val label = feed.title?.takeIf { it.isNotBlank() } ?: sourceLabel

            for (entry in feed.items) {
                val entryTitle = entry.title?.takeIf { it.isNotBlank() }
                for (att in entry.attachments) {
                    val normalizedUrl = att.url?.let(MediaClassifier::normalizeHttpUrl) ?: continue
                    val classified = MediaClassifier.classify(
                        pathOrUrl = normalizedUrl,
                        mimeTypeHint = att.mimeType
                    )
                    if (classified == null) {
                        skipped++
                        continue
                    }
                    val item = buildMediaItem(
                        normalizedUrl = normalizedUrl,
                        classified = classified,
                        title = att.title?.takeIf { it.isNotBlank() } ?: entryTitle,
                        thumbnailUrl = entry.image?.let(MediaClassifier::normalizeHttpUrl)
                            ?: if (classified.mediaType == MediaType.IMAGE) normalizedUrl else null,
                        sizeBytes = att.sizeInBytes?.takeIf { it > 0L },
                        sourceLabel = label
                    )
                    if (seenKeys.add(item.dedupKey)) items += item else skipped++
                }

                // Include item-level cover image if no attachments were present
                if (entry.attachments.isEmpty() && !entry.image.isNullOrBlank()) {
                    val normalizedImage = MediaClassifier.normalizeHttpUrl(entry.image)
                    val classified = normalizedImage?.let {
                        MediaClassifier.classify(it, typeHint = "image")
                    }
                    if (normalizedImage != null && classified != null) {
                        val item = buildMediaItem(
                            normalizedUrl = normalizedImage,
                            classified = classified,
                            title = entryTitle,
                            thumbnailUrl = normalizedImage,
                            sizeBytes = null,
                            sourceLabel = label
                        )
                        if (seenKeys.add(item.dedupKey)) items += item else skipped++
                    }
                }
            }

            if (items.isNotEmpty()) {
                return SourceParseResult.Success(
                    items = items,
                    sourceSummary = "Found ${items.size} media item(s) in $label",
                    skippedCount = skipped
                )
            }
        }

        return ArchiveImportAdapter.parseJsonText(json, rawJson, sourceLabel)
    }

    fun parseRssOrAtomXml(
        xml: String,
        baseUrl: String,
        sourceLabel: String
    ): SourceParseResult {
        val doc = runCatching {
            val factory = DocumentBuilderFactory.newInstance().apply {
                isNamespaceAware = true
                // Harden XML parser against XXE / external DTD attacks
                setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
                runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
                runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
                runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
                isExpandEntityReferences = false
            }
            factory.newDocumentBuilder().parse(InputSource(StringReader(xml)))
        }.getOrElse { ex ->
            return SourceParseResult.Error("Could not parse profile feed XML: ${ex.message ?: "malformed XML"}")
        }

        val feedTitle = doc.getElementsByTagName("title")
            .takeIf { it.length > 0 }
            ?.item(0)
            ?.textContent
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: sourceLabel

        val items = mutableListOf<MediaItem>()
        val seenKeys = mutableSetOf<String>()
        var skipped = 0

        val nodes = buildList<Element> {
            val rssItems = doc.getElementsByTagName("item")
            for (i in 0 until rssItems.length) {
                (rssItems.item(i) as? Element)?.let(::add)
            }
            if (isEmpty()) {
                val atomEntries = doc.getElementsByTagName("entry")
                for (i in 0 until atomEntries.length) {
                    (atomEntries.item(i) as? Element)?.let(::add)
                }
            }
        }

        for (node in nodes) {
            val itemTitle = firstChildText(node, "title")
            val thumb = findMediaThumbnail(node, baseUrl)

            // 1. RSS <enclosure url="" type="" length="">
            val enclosures = node.getElementsByTagName("enclosure")
            for (i in 0 until enclosures.length) {
                val el = enclosures.item(i) as? Element ?: continue
                val url = resolveUrl(baseUrl, el.getAttribute("url")) ?: continue
                val mime = el.getAttribute("type").takeIf { it.isNotBlank() }
                val length = el.getAttribute("length").toLongOrNull()?.takeIf { it > 0L }
                val classified = MediaClassifier.classify(url, mimeTypeHint = mime)
                if (classified == null) {
                    skipped++
                    continue
                }
                val item = buildMediaItem(
                    normalizedUrl = url,
                    classified = classified,
                    title = itemTitle,
                    thumbnailUrl = thumb ?: if (classified.mediaType == MediaType.IMAGE) url else null,
                    sizeBytes = length,
                    sourceLabel = feedTitle
                )
                if (seenKeys.add(item.dedupKey)) items += item else skipped++
            }

            // 2. Media RSS <media:content url="" type="" medium="" fileSize="">
            val mediaContents = node.getElementsByTagNameNS("*", "content")
            for (i in 0 until mediaContents.length) {
                val el = mediaContents.item(i) as? Element ?: continue
                val url = resolveUrl(baseUrl, el.getAttribute("url")) ?: continue
                val mime = el.getAttribute("type").takeIf { it.isNotBlank() }
                val medium = el.getAttribute("medium").takeIf { it.isNotBlank() }
                val fileSize = el.getAttribute("fileSize").toLongOrNull()?.takeIf { it > 0L }
                val classified = MediaClassifier.classify(url, mimeTypeHint = mime, typeHint = medium)
                if (classified == null) {
                    skipped++
                    continue
                }
                val item = buildMediaItem(
                    normalizedUrl = url,
                    classified = classified,
                    title = itemTitle,
                    thumbnailUrl = thumb ?: if (classified.mediaType == MediaType.IMAGE) url else null,
                    sizeBytes = fileSize,
                    sourceLabel = feedTitle
                )
                if (seenKeys.add(item.dedupKey)) items += item else skipped++
            }

            // 3. Atom <link rel="enclosure" href="" type="" length="">
            val links = node.getElementsByTagName("link")
            for (i in 0 until links.length) {
                val el = links.item(i) as? Element ?: continue
                if (!el.getAttribute("rel").equals("enclosure", ignoreCase = true)) continue
                val url = resolveUrl(baseUrl, el.getAttribute("href")) ?: continue
                val mime = el.getAttribute("type").takeIf { it.isNotBlank() }
                val length = el.getAttribute("length").toLongOrNull()?.takeIf { it > 0L }
                val classified = MediaClassifier.classify(url, mimeTypeHint = mime)
                if (classified == null) {
                    skipped++
                    continue
                }
                val item = buildMediaItem(
                    normalizedUrl = url,
                    classified = classified,
                    title = itemTitle,
                    thumbnailUrl = thumb ?: if (classified.mediaType == MediaType.IMAGE) url else null,
                    sizeBytes = length,
                    sourceLabel = feedTitle
                )
                if (seenKeys.add(item.dedupKey)) items += item else skipped++
            }
        }

        return if (items.isEmpty()) {
            SourceParseResult.Error("No photo or video enclosures were found in $feedTitle.")
        } else {
            SourceParseResult.Success(
                items = items,
                sourceSummary = "Found ${items.size} media item(s) in $feedTitle",
                skippedCount = skipped
            )
        }
    }

    fun discoverFeedUrlsAndOpenGraph(
        html: String,
        baseUrl: String,
        sourceLabel: String
    ): HtmlDiscoveryResult {
        val pageTitle = titleTagRegex.find(html)
            ?.groupValues
            ?.getOrNull(1)
            ?.replace(Regex("""\s+"""), " ")
            ?.trim()
            ?.takeIf { it.isNotBlank() }

        val resolvedLabel = pageTitle ?: sourceLabel
        val feedUrls = mutableListOf<String>()
        val seenFeeds = mutableSetOf<String>()

        for (match in linkTagRegex.findAll(html)) {
            val attrs = parseAttributes(match.value)
            val rel = attrs["rel"]?.lowercase(Locale.ROOT).orEmpty()
            val type = attrs["type"]?.lowercase(Locale.ROOT).orEmpty()
            val href = attrs["href"] ?: continue
            val isFeed = rel.contains("alternate") && (
                type.contains("rss") ||
                    type.contains("atom") ||
                    type.contains("feed+json") ||
                    type.contains("json")
                )
            if (isFeed) {
                resolveUrl(baseUrl, href)?.let { resolved ->
                    if (seenFeeds.add(resolved)) feedUrls += resolved
                }
            }
        }

        val mediaItems = mutableListOf<MediaItem>()
        val seenMedia = mutableSetOf<String>()
        var previewThumbnail: String? = null

        val metas = metaTagRegex.findAll(html).map { parseAttributes(it.value) }.toList()
        for (attrs in metas) {
            val key = (attrs["property"] ?: attrs["name"])?.lowercase(Locale.ROOT) ?: continue
            if (key == "og:image" || key == "og:image:secure_url" || key == "twitter:image") {
                resolveUrl(baseUrl, attrs["content"])?.let { url ->
                    if (previewThumbnail == null) previewThumbnail = url
                }
            }
        }

        for (attrs in metas) {
            val key = (attrs["property"] ?: attrs["name"])?.lowercase(Locale.ROOT) ?: continue
            val typeHint = when (key) {
                "og:image", "og:image:secure_url", "twitter:image" -> "image"
                "og:video", "og:video:secure_url", "og:video:url" -> "video"
                else -> continue
            }
            val url = resolveUrl(baseUrl, attrs["content"]) ?: continue
            val classified = MediaClassifier.classify(url, typeHint = typeHint) ?: continue
            val item = buildMediaItem(
                normalizedUrl = url,
                classified = classified,
                title = resolvedLabel,
                thumbnailUrl = if (classified.mediaType == MediaType.IMAGE) url else previewThumbnail,
                sizeBytes = null,
                sourceLabel = resolvedLabel
            )
            if (seenMedia.add(item.dedupKey)) mediaItems += item
        }

        return HtmlDiscoveryResult(
            feedUrls = feedUrls,
            mediaItems = mediaItems,
            pageTitle = pageTitle
        )
    }

    internal fun resolveUrl(baseUrl: String, rawCandidate: String?): String? {
        val candidate = rawCandidate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val resolved = runCatching {
            URI(baseUrl).resolve(candidate).toString()
        }.getOrDefault(candidate)
        return MediaClassifier.normalizeHttpUrl(resolved)
    }

    private fun buildMediaItem(
        normalizedUrl: String,
        classified: com.example.mediaarchiver.data.model.ClassifiedMedia,
        title: String?,
        thumbnailUrl: String?,
        sizeBytes: Long?,
        sourceLabel: String
    ): MediaItem {
        val prefix = if (classified.mediaType == MediaType.IMAGE) "photo" else "video"
        val fileName = MediaClassifier.deriveSafeFileName(
            rawNameOrUrl = normalizedUrl,
            fallbackPrefix = "${prefix}_${MediaClassifier.stableId(normalizedUrl).take(8)}",
            extension = classified.extension
        )
        return MediaItem(
            id = MediaClassifier.stableId("url:$normalizedUrl"),
            title = title?.takeIf { it.isNotBlank() }
                ?: fileName.substringBeforeLast('.').replace('_', ' '),
            fileName = fileName,
            sourceUri = normalizedUrl,
            mediaType = classified.mediaType,
            mimeType = classified.mimeType,
            sourceKind = SourceKind.DIRECT_URL,
            thumbnailUrl = thumbnailUrl,
            sizeBytes = sizeBytes,
            sourceLabel = sourceLabel
        )
    }

    private fun parseAttributes(tag: String): Map<String, String> =
        buildMap {
            for (match in attrRegex.findAll(tag)) {
                val key = match.groupValues[1].lowercase(Locale.ROOT)
                val value = match.groupValues[2]
                    .ifEmpty { match.groupValues[3] }
                    .ifEmpty { match.groupValues[4] }
                put(key, value)
            }
        }

    private fun firstChildText(element: Element, localName: String): String? {
        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            if (child.nodeType == Node.ELEMENT_NODE && child.nodeName.equals(localName, ignoreCase = true)) {
                return child.textContent?.trim()?.takeIf { it.isNotBlank() }
            }
        }
        return null
    }

    private fun findMediaThumbnail(element: Element, baseUrl: String): String? {
        val thumbs = element.getElementsByTagNameNS("*", "thumbnail")
        for (i in 0 until thumbs.length) {
            val el = thumbs.item(i) as? Element ?: continue
            resolveUrl(baseUrl, el.getAttribute("url"))?.let { return it }
        }
        return null
    }
}
