package com.example.mediaarchiver.data.source

import com.example.mediaarchiver.data.model.MediaItem

/**
 * Outcome returned by any [MediaSourceAdapter] when inspecting user input or an imported file.
 */
sealed interface SourceParseResult {
    data class Success(
        val items: List<MediaItem>,
        val sourceSummary: String,
        val skippedCount: Int = 0
    ) : SourceParseResult

    data class Error(val message: String) : SourceParseResult
}

/**
 * Pluggable source parser that turns authorized user-supplied input (direct URL, local archive,
 * or manifest) into normalized, selectable [MediaItem] rows.
 */
interface MediaSourceAdapter {
    /** Identifier for diagnostics and UI source badges. */
    val adapterName: String

    /** Returns true if this adapter can handle the given input string (URL or content URI). */
    fun canHandle(input: String): Boolean

    /** Inspects [input] without downloading full media payloads. */
    suspend fun parse(input: String): SourceParseResult
}
