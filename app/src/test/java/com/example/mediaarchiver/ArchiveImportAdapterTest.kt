package com.example.mediaarchiver

import com.example.mediaarchiver.data.model.MediaType
import com.example.mediaarchiver.data.model.SourceKind
import com.example.mediaarchiver.data.source.ArchiveImportAdapter
import com.example.mediaarchiver.data.source.SourceParseResult
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ArchiveImportAdapterTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun `parseJsonText extracts valid media and skips duplicates and invalid urls`() {
        val raw = """
            {
              "source": "Album Export",
              "items": [
                { "url": "https://example.org/a.jpg", "title": "Photo A" },
                { "url": "https://example.org/a.jpg", "title": "Duplicate A" },
                { "url": "https://example.org/b.mp4", "title": "Clip B", "type": "video" },
                { "url": "file:///local/secret.jpg", "title": "Unsafe" },
                { "url": "https://example.org/readme.txt", "title": "Text" }
              ]
            }
        """.trimIndent()

        val result = ArchiveImportAdapter.parseJsonText(json, raw, "export.json")
        assertTrue(result is SourceParseResult.Success)
        val success = result as SourceParseResult.Success
        assertEquals(2, success.items.size)
        assertEquals(3, success.skippedCount)
        assertEquals(MediaType.IMAGE, success.items[0].mediaType)
        assertEquals(MediaType.VIDEO, success.items[1].mediaType)
        assertEquals("Album Export", success.items[0].sourceLabel)
    }

    @Test
    fun `parseZipStream reads safe media entries and nested json manifest while skipping traversal`() {
        val zipBytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zos ->
                zos.putNextEntry(ZipEntry("photos/cover.png"))
                zos.write(byteArrayOf(1, 2, 3, 4))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("videos/intro.mp4"))
                zos.write(byteArrayOf(5, 6, 7, 8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("../traversal.jpg"))
                zos.write(byteArrayOf(9, 9))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("__MACOSX/._cover.png"))
                zos.write(byteArrayOf(0))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("manifest.json"))
                val nestedJson = """
                    {
                      "source": "Nested",
                      "items": [
                        { "url": "https://example.org/remote.webp", "title": "Remote" }
                      ]
                    }
                """.trimIndent()
                zos.write(nestedJson.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }.toByteArray()

        val result = ArchiveImportAdapter.parseZipStream(
            json = json,
            inputStream = ByteArrayInputStream(zipBytes),
            archiveUri = "content://com.example.docs/archive.zip",
            archiveDisplayName = "archive.zip"
        )

        assertTrue(result is SourceParseResult.Success)
        val success = result as SourceParseResult.Success
        assertEquals(3, success.items.size)
        assertEquals(2, success.skippedCount)
        assertTrue(success.items.any { it.sourceKind == SourceKind.ZIP_ENTRY && it.fileName == "cover.png" })
        assertTrue(success.items.any { it.sourceKind == SourceKind.ZIP_ENTRY && it.fileName == "intro.mp4" })
        assertTrue(success.items.any { it.sourceKind == SourceKind.DIRECT_URL && it.fileName == "remote.webp" })
    }

    @Test
    fun `parseJsonText returns error on malformed json`() {
        val result = ArchiveImportAdapter.parseJsonText(json, "{ broken json", "bad.json")
        assertTrue(result is SourceParseResult.Error)
    }
}
