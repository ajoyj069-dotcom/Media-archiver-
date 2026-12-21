package com.example.mediaarchiver

import com.example.mediaarchiver.data.model.MediaClassifier
import com.example.mediaarchiver.data.model.MediaItem
import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class MediaClassifierTest {

    @Test
    fun `extractFirstHttpUrl pulls clean url from shared text`() {
        val shared = "Check out this photo: https://example.org/gallery/sunset.jpg?width=1200."
        assertEquals(
            "https://example.org/gallery/sunset.jpg?width=1200",
            MediaClassifier.extractFirstHttpUrl(shared)
        )
    }

    @Test
    fun `normalizeHttpUrl rejects non-http schemes and malformed strings`() {
        assertNull(MediaClassifier.normalizeHttpUrl("file:///sdcard/photo.jpg"))
        assertNull(MediaClassifier.normalizeHttpUrl("javascript:alert(1)"))
        assertNull(MediaClassifier.normalizeHttpUrl("not a url"))
        assertNull(MediaClassifier.normalizeHttpUrl("https://"))
        assertNotNull(MediaClassifier.normalizeHttpUrl("https://cdn.example.org/image.png"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://example.org/a.jpg",
            "https://example.org/b.JPEG?token=abc",
            "photos/sample.webp",
            "archive/shot.heic"
        ]
    )
    fun `classify detects supported image paths`(input: String) {
        val result = MediaClassifier.classify(input)
        assertNotNull(result)
        assertEquals(MediaType.IMAGE, result?.mediaType)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://example.org/clip.mp4",
            "https://example.org/movie.mov#t=10",
            "videos/demo.webm",
            "exports/capture.mkv"
        ]
    )
    fun `classify detects supported video paths`(input: String) {
        val result = MediaClassifier.classify(input)
        assertNotNull(result)
        assertEquals(MediaType.VIDEO, result?.mediaType)
    }

    @Test
    fun `classify prefers explicit mime type over extension`() {
        val result = MediaClassifier.classify(
            pathOrUrl = "https://example.org/download?id=42",
            mimeTypeHint = "video/mp4; charset=binary"
        )
        assertNotNull(result)
        assertEquals(MediaType.VIDEO, result?.mediaType)
        assertEquals("video/mp4", result?.mimeType)
        assertEquals("mp4", result?.extension)
    }

    @Test
    fun `classify returns null for unsupported non-media files`() {
        assertNull(MediaClassifier.classify("https://example.org/page.html"))
        assertNull(MediaClassifier.classify("docs/archive.pdf"))
    }

    @Test
    fun `isSafeArchiveMediaPath rejects Zip Slip traversal and macOS metadata`() {
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("../evil.jpg"))
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("folder/../../etc/passwd.jpg"))
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("/abs/path.png"))
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("C:\\Windows\\img.png"))
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("__MACOSX/._photo.jpg"))
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("photos/.DS_Store"))
        assertFalse(MediaClassifier.isSafeArchiveMediaPath("photos/"))

        assertTrue(MediaClassifier.isSafeArchiveMediaPath("photos/trip/beach_01.jpg"))
        assertTrue(MediaClassifier.isSafeArchiveMediaPath("videos/clip.mp4"))
    }

    @Test
    fun `deriveSafeFileName strips query strings and unsafe characters`() {
        val name = MediaClassifier.deriveSafeFileName(
            rawNameOrUrl = "https://example.org/media/my photo (1).jpg?sig=xyz",
            fallbackPrefix = "photo",
            extension = "jpg"
        )
        assertEquals("my_photo_1_.jpg", name)
    }

    @Test
    fun `stable source ids deduplicate local downloader results`() {
        fun item(path: String) = MediaItem(
            id = "same-file",
            title = "Same file",
            fileName = "same.jpg",
            sourceUri = path,
            mediaType = MediaType.IMAGE,
            mimeType = "image/jpeg",
            sourceKind = SourceKind.LOCAL_FILE,
            stableSourceId = "instaloader:profile:post-1"
        )

        assertEquals(
            item("file:///data/user/0/app/files/python-downloaders/one/same.jpg").dedupKey,
            item("file:///data/user/0/app/files/python-downloaders/two/same.jpg").dedupKey
        )
    }
}
