package com.example.mediaarchiver

import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.source.ProfileLinkKind
import com.example.mediaarchiver.data.source.ProfileLinkParsers
import com.example.mediaarchiver.data.source.SourceParseResult
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class ProfileLinkAdapterTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun `classifyProfileUrl recognizes Mastodon @handle and users paths`() {
        val atProfile = ProfileLinkParsers.classifyProfileUrl("https://mastodon.social/@gargron")
        assertNotNull(atProfile)
        assertEquals(ProfileLinkKind.FEDIVERSE_MASTODON, atProfile?.kind)
        assertEquals("@gargron@mastodon.social", atProfile?.label)
        assertEquals(
            "https://mastodon.social/api/v1/accounts/lookup?acct=gargron",
            atProfile?.mastodonRef?.lookupUrl
        )

        val usersProfile = ProfileLinkParsers.classifyProfileUrl("https://fosstodon.org/users/alice/statuses")
        assertNotNull(usersProfile)
        assertEquals(ProfileLinkKind.FEDIVERSE_MASTODON, usersProfile?.kind)
        assertEquals("alice", usersProfile?.mastodonRef?.handle)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://www.instagram.com/creator/",
            "https://tiktok.com/@artist",
            "https://x.com/handle",
            "https://twitter.com/handle",
            "https://www.facebook.com/page",
            "https://threads.net/@person",
            "https://www.linkedin.com/in/profile"
        ]
    )
    fun `classifyProfileUrl flags auth-walled social networks honestly`(url: String) {
        val result = ProfileLinkParsers.classifyProfileUrl(url)
        assertNotNull(result)
        assertEquals(ProfileLinkKind.WALLED_SOCIAL_PLATFORM, result?.kind)
    }

    @Test
    fun `classifyProfileUrl recognizes RSS, Atom, and JSON feed profile links`() {
        assertEquals(
            ProfileLinkKind.FEED_OR_MANIFEST,
            ProfileLinkParsers.classifyProfileUrl("https://studio.example.org/photos/feed.xml")?.kind
        )
        assertEquals(
            ProfileLinkKind.FEED_OR_MANIFEST,
            ProfileLinkParsers.classifyProfileUrl("https://studio.example.org/profile.json")?.kind
        )
        assertEquals(
            ProfileLinkKind.PUBLIC_WEB_PROFILE,
            ProfileLinkParsers.classifyProfileUrl("https://studio.example.org/portfolio")?.kind
        )
    }

    @Test
    fun `parseMastodonStatusesJson extracts photos, videos, and skips unsupported attachments`() {
        val statusesJson = """
            [
              {
                "id": "101",
                "content": "<p>Morning hike in the Alps</p>",
                "media_attachments": [
                  {
                    "id": "a1",
                    "type": "image",
                    "url": "https://files.mastodon.social/media/photo1.jpg",
                    "preview_url": "https://files.mastodon.social/media/thumb1.jpg",
                    "description": "Snowy ridge"
                  },
                  {
                    "id": "a2",
                    "type": "gifv",
                    "url": "https://files.mastodon.social/media/loop.mp4"
                  },
                  {
                    "id": "a3",
                    "type": "audio",
                    "url": "https://files.mastodon.social/media/voice.mp3"
                  }
                ]
              }
            ]
        """.trimIndent()

        val result = ProfileLinkParsers.parseMastodonStatusesJson(json, statusesJson, "@hiker@mastodon.social")
        assertTrue(result is SourceParseResult.Success)
        val success = result as SourceParseResult.Success
        assertEquals(2, success.items.size)
        assertEquals(1, success.skippedCount)
        assertEquals(MediaType.IMAGE, success.items[0].mediaType)
        assertEquals("Snowy ridge", success.items[0].title)
        assertEquals(MediaType.VIDEO, success.items[1].mediaType)
    }

    @Test
    fun `parseRssOrAtomXml reads enclosures and media content tags`() {
        val rssXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/">
              <channel>
                <title>Studio Feed</title>
                <item>
                  <title>Harbor Dusk</title>
                  <enclosure url="https://studio.example.org/img/harbor.jpg" type="image/jpeg" length="204800" />
                </item>
                <item>
                  <title>Drone Reel</title>
                  <media:content url="/clips/drone.mp4" type="video/mp4" fileSize="5242880" />
                  <media:thumbnail url="/thumbs/drone.jpg" />
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val result = ProfileLinkParsers.parseRssOrAtomXml(
            xml = rssXml,
            baseUrl = "https://studio.example.org/feed.xml",
            sourceLabel = "studio.example.org"
        )
        assertTrue(result is SourceParseResult.Success)
        val success = result as SourceParseResult.Success
        assertEquals(2, success.items.size)
        assertEquals("https://studio.example.org/clips/drone.mp4", success.items[1].sourceUri)
        assertEquals("https://studio.example.org/thumbs/drone.jpg", success.items[1].thumbnailUrl)
        assertEquals(5242880L, success.items[1].sizeBytes)
    }

    @Test
    fun `parseJsonFeedOrManifest extracts JSON Feed 1_1 attachments`() {
        val feedJson = """
            {
              "version": "https://jsonfeed.org/version/1.1",
              "title": "Creator Log",
              "items": [
                {
                  "id": "p1",
                  "title": "Desert Light",
                  "attachments": [
                    {
                      "url": "https://creator.example.org/media/desert.webp",
                      "mime_type": "image/webp",
                      "size_in_bytes": 182400
                    }
                  ]
                }
              ]
            }
        """.trimIndent()

        val result = ProfileLinkParsers.parseJsonFeedOrManifest(json, feedJson, "creator.example.org")
        assertTrue(result is SourceParseResult.Success)
        val success = result as SourceParseResult.Success
        assertEquals(1, success.items.size)
        assertEquals("Creator Log", success.items[0].sourceLabel)
        assertEquals(MediaType.IMAGE, success.items[0].mediaType)
    }

    @Test
    fun `discoverFeedUrlsAndOpenGraph resolves relative feed links and og media tags`() {
        val html = """
            <html>
              <head>
                <title>Alex Photo Studio</title>
                <link rel="alternate" type="application/rss+xml" href="/photos/feed.xml" />
                <meta property="og:image" content="/assets/cover.jpg" />
                <meta property="og:video" content="https://cdn.example.org/intro.mp4" />
              </head>
            </html>
        """.trimIndent()

        val discovered = ProfileLinkParsers.discoverFeedUrlsAndOpenGraph(
            html = html,
            baseUrl = "https://alex.example.org/@alex",
            sourceLabel = "alex.example.org"
        )

        assertEquals("Alex Photo Studio", discovered.pageTitle)
        assertEquals(listOf("https://alex.example.org/photos/feed.xml"), discovered.feedUrls)
        assertEquals(2, discovered.mediaItems.size)
        assertEquals("https://alex.example.org/assets/cover.jpg", discovered.mediaItems[0].sourceUri)
        assertEquals(MediaType.VIDEO, discovered.mediaItems[1].mediaType)
    }
}
