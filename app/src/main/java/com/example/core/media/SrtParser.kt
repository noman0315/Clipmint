package com.example.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pure-Kotlin parser for local .SRT and .VTT subtitle files.
 * Converts subtitle cues into [TranscriptChunkResult] with proportionally
 * distributed word-level timestamps so ranking, pause cutting, and karaoke
 * captions work without calling Whisper or consuming transcription quota.
 */
object SrtParser {

    private val timestampLineRegex = Regex(
        """^(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})"""
    )
    private val htmlTagRegex = Regex("""<[^>]+>""")
    private val assTagRegex = Regex("""\{\\[^}]*\}""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun getDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "subtitles.srt"
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "subtitles.srt"
        }
    }

    suspend fun readSubtitleFromUri(
        context: Context,
        uri: Uri,
        languageCode: String
    ): Result<TranscriptChunkResult> = withContext(Dispatchers.IO) {
        try {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                val maxBytes = 5 * 1024 * 1024
                val buf = ByteArray(8192)
                val out = java.io.ByteArrayOutputStream()
                var read: Int
                while (stream.read(buf).also { read = it } != -1) {
                    if (out.size() + read > maxBytes) {
                        return@withContext Result.failure(
                            IllegalStateException("Subtitle file is too large (max 5 MB).")
                        )
                    }
                    out.write(buf, 0, read)
                }
                out.toString(Charsets.UTF_8.name())
            } ?: return@withContext Result.failure(
                IllegalStateException("Could not open the selected subtitle file.")
            )
            parse(raw, languageCode)
        } catch (t: Throwable) {
            Result.failure(
                IllegalStateException("Failed to read subtitle file: ${t.message ?: t.javaClass.simpleName}")
            )
        }
    }

    fun parse(rawContent: String, languageCode: String = "en"): Result<TranscriptChunkResult> {
        val cleaned = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .trim()

        if (cleaned.isEmpty()) {
            return Result.failure(IllegalStateException("Subtitle file is empty."))
        }

        val blocks = cleaned.split(Regex("""\n\s*\n+"""))
        val segments = mutableListOf<TranscriptSegment>()
        val words = mutableListOf<TranscriptWord>()
        val fullText = StringBuilder()
        var lastCueText = ""

        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) continue
            if (lines[0].startsWith("WEBVTT", ignoreCase = true) ||
                lines[0].startsWith("NOTE", ignoreCase = true) ||
                lines[0].startsWith("STYLE", ignoreCase = true)
            ) continue

            val timeIdx = lines.indexOfFirst { timestampLineRegex.containsMatchIn(it) }
            if (timeIdx < 0) continue

            val match = timestampLineRegex.find(lines[timeIdx]) ?: continue
            val startSec = toSeconds(
                hours = match.groupValues[1],
                minutes = match.groupValues[2],
                seconds = match.groupValues[3],
                millis = match.groupValues[4]
            )
            val endSec = toSeconds(
                hours = match.groupValues[5],
                minutes = match.groupValues[6],
                seconds = match.groupValues[7],
                millis = match.groupValues[8]
            )
            if (endSec <= startSec + 0.05) continue

            val rawCueText = lines.drop(timeIdx + 1)
                .joinToString(" ")
                .replace(htmlTagRegex, " ")
                .replace(assTagRegex, " ")
                .replace(multiSpaceRegex, " ")
                .trim()

            if (rawCueText.isEmpty()) continue
            // Skip identical consecutive cues produced by some auto-caption tools
            if (rawCueText.equals(lastCueText, ignoreCase = true) && segments.isNotEmpty()) {
                val prev = segments.last()
                if (startSec - prev.end < 0.8) {
                    segments[segments.lastIndex] = prev.copy(end = maxOf(prev.end, endSec))
                    continue
                }
            }
            lastCueText = rawCueText

            segments.add(TranscriptSegment(text = rawCueText, start = startSec, end = endSec))
            if (fullText.isNotEmpty()) fullText.append(' ')
            fullText.append(rawCueText)

            val tokens = rawCueText.split(" ").filter { it.isNotBlank() }
            if (tokens.isNotEmpty()) {
                val duration = (endSec - startSec).coerceAtLeast(0.1)
                val totalWeight = tokens.sumOf { it.length.coerceAtLeast(1) }.toDouble()
                var cursor = startSec
                tokens.forEachIndexed { idx, token ->
                    val wFrac = token.length.coerceAtLeast(1) / totalWeight
                    val wEnd = if (idx == tokens.lastIndex) endSec else (cursor + duration * wFrac).coerceAtMost(endSec)
                    words.add(
                        TranscriptWord(
                            word = token,
                            start = cursor,
                            end = maxOf(cursor + 0.05, wEnd).coerceAtMost(endSec + 0.05)
                        )
                    )
                    cursor = wEnd
                }
            }
        }

        if (segments.isEmpty() || words.isEmpty()) {
            return Result.failure(
                IllegalStateException("No valid .SRT / .VTT subtitle lines found in this file.")
            )
        }

        return Result.success(
            TranscriptChunkResult(
                language = languageCode.ifBlank { "en" },
                text = fullText.toString(),
                segments = segments,
                words = words
            )
        )
    }

    private fun toSeconds(hours: String, minutes: String, seconds: String, millis: String): Double {
        val h = hours.trimEnd(':').toDoubleOrNull() ?: 0.0
        val m = minutes.toDoubleOrNull() ?: 0.0
        val s = seconds.toDoubleOrNull() ?: 0.0
        val msPadded = millis.padEnd(3, '0').take(3).toDoubleOrNull() ?: 0.0
        return h * 3600.0 + m * 60.0 + s + (msPadded / 1000.0)
    }
}
