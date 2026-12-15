package com.example.core.ranking

import org.json.JSONObject

data class ExactTimeRange(
    val startSeconds: Double,
    val endSeconds: Double
)

data class ParsedPromptOptions(
    val exactRange: ExactTimeRange? = null,
    val numClips: Int? = null,
    val minClipSeconds: Int? = null,
    val maxClipSeconds: Int? = null,
    val aspectRatio: String? = null,
    val contentKind: String? = null,
    val layout: String? = null,
    val captionPreset: String? = null,
    val captionPosition: String? = null,
    val captionSize: String? = null,
    val cutPauses: Boolean? = null,
    val punchIns: Boolean? = null,
    val emoji: Boolean? = null,
    val titleOnScreen: Boolean? = null,
    val hookLine: Boolean? = null,
    val reply: String = ""
)

object PromptParser {
    private val rangeRegex = Regex(
        """(?:cut\s+|clip\s+|from\s+)?(\d{1,2}:\d{2}(?::\d{2})?)\s*(?:to|-|–|—|until)\s*(\d{1,2}:\d{2}(?::\d{2})?)""",
        RegexOption.IGNORE_CASE
    )
    private val clipCountRegex = Regex(
        """\b(\d{1,3})\s*(?:clips?|shorts?|reels?|moments?|highlights?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val secondsRangeRegex = Regex(
        """\b(?:between\s+)?(\d{1,3})\s*(?:-|–|—|to|and|se)\s*(\d{1,3})\s*(?:sec|secs|seconds?|s)\b""",
        RegexOption.IGNORE_CASE
    )
    private val secondsRegex = Regex(
        """\b(\d{1,3})\s*(?:sec|secs|seconds?|s)\b""",
        RegexOption.IGNORE_CASE
    )

    fun parseTimestampToSeconds(raw: String): Double? {
        val parts = raw.trim().split(":").mapNotNull { it.toDoubleOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60.0 + parts[1]
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            else -> null
        }
    }

    fun formatSeconds(seconds: Double): String {
        val total = seconds.toLong().coerceAtLeast(0L)
        val h = total / 3600L
        val m = (total % 3600L) / 60L
        val s = total % 60L
        return if (h > 0L) String.format("%d:%02d:%02d", h, m, s)
        else String.format("%d:%02d", m, s)
    }

    fun parseLocal(prompt: String, defaultClipCount: Int = 5): ParsedPromptOptions {
        val text = prompt.trim()
        if (text.isEmpty()) {
            return ParsedPromptOptions(
                reply = "Will pick $defaultClipCount best moments automatically."
            )
        }
        val lower = text.lowercase()

        // 1. Exact range check (skips ranking!)
        val exactRange = rangeRegex.find(text)?.let { match ->
            val start = parseTimestampToSeconds(match.groupValues[1])
            val end = parseTimestampToSeconds(match.groupValues[2])
            if (start != null && end != null && end > start + 1.0) {
                ExactTimeRange(start, end)
            } else null
        }

        // 2. Clip count
        val numClips = clipCountRegex.find(text)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 100)

        // 3. Target duration (supports ranges like "10 - 12 second", "10-12s", "10 to 12 sec", "10 se 12 sec")
        val rangeMatch = if (exactRange == null) secondsRangeRegex.find(text) else null
        val (minSec, maxSec, targetSec) = if (rangeMatch != null) {
            val a = rangeMatch.groupValues[1].toIntOrNull()
            val b = rangeMatch.groupValues[2].toIntOrNull()
            if (a != null && b != null) {
                val lo = minOf(a, b).coerceIn(3, 240)
                val hi = maxOf(a, b).coerceIn(lo, 240)
                Triple(lo, hi, null)
            } else Triple(null, null, null)
        } else {
            val single = secondsRegex.find(text)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(3, 240)
            Triple(
                single?.let { (it - 2).coerceAtLeast(3) },
                single?.let { (it + 2).coerceAtMost(240) },
                single
            )
        }

        // 4. Aspect ratio
        val aspect = when {
            "9:16" in lower || "vertical" in lower -> "9:16"
            "4:5" in lower -> "4:5"
            "1:1" in lower || "square" in lower -> "1:1"
            "16:9" in lower || "landscape" in lower || "horizontal" in lower -> "16:9"
            else -> null
        }

        // 5. Content kind
        val kind = when {
            "stream" in lower || "gaming" in lower || "gameplay" in lower -> "stream"
            "podcast" in lower || "interview" in lower || "debate" in lower -> "podcast"
            "vlog" in lower -> "vlog"
            "tutorial" in lower || "guide" in lower || "how to" in lower -> "tutorial"
            "sport" in lower || "fight" in lower || "ufc" in lower || "match" in lower -> "sports"
            else -> null
        }

        // 6. Captions preset
        val captionPreset = when {
            "no caption" in lower || "captions off" in lower || "without caption" in lower -> "off"
            "comic" in lower -> "comic"
            "punch" in lower -> "punch"
            "clean" in lower -> "clean"
            "bold" in lower -> "bold"
            else -> null
        }

        val reply = buildString {
            if (exactRange != null) {
                append("Exact cut from ${formatSeconds(exactRange.startSeconds)} to ${formatSeconds(exactRange.endSeconds)} (skips ranking).")
            } else {
                append("${numClips ?: defaultClipCount} clips")
                if (kind != null) append(" ($kind)")
                when {
                    minSec != null && maxSec != null && targetSec == null ->
                        append(", ${minSec}-${maxSec}s each")
                    targetSec != null ->
                        append(", ~${targetSec}s each")
                }
                if (aspect != null) append(", $aspect")
                append(".")
            }
        }

        return ParsedPromptOptions(
            exactRange = exactRange,
            numClips = numClips,
            minClipSeconds = minSec,
            maxClipSeconds = maxSec,
            aspectRatio = aspect,
            contentKind = kind,
            captionPreset = captionPreset,
            cutPauses = when {
                "no cut pause" in lower || "keep pauses" in lower -> false
                "cut pause" in lower || "remove silence" in lower -> true
                else -> null
            },
            punchIns = when {
                "no zoom" in lower || "no punch" in lower -> false
                "zoom" in lower || "punch in" in lower -> true
                else -> null
            },
            emoji = when {
                "no emoji" in lower -> false
                "emoji" in lower -> true
                else -> null
            },
            titleOnScreen = when {
                "no title" in lower -> false
                "title on top" in lower || "keep title" in lower -> true
                else -> null
            },
            hookLine = when {
                "no hook" in lower -> false
                else -> null
            },
            reply = reply
        )
    }

    fun mergeWithLlmJson(local: ParsedPromptOptions, jsonRaw: String): ParsedPromptOptions {
        return try {
            val cleaned = stripCodeFences(jsonRaw)
            val obj = JSONObject(cleaned)
            val clipSeconds = obj.optJSONArray("clip_seconds")
            ParsedPromptOptions(
                exactRange = local.exactRange,
                numClips = local.numClips ?: obj.optInt("num_clips", -1).takeIf { it in 1..100 },
                minClipSeconds = local.minClipSeconds ?: clipSeconds?.optInt(0, -1)?.takeIf { it in 5..240 },
                maxClipSeconds = local.maxClipSeconds ?: clipSeconds?.optInt(1, -1)?.takeIf { it in 5..240 },
                aspectRatio = local.aspectRatio ?: obj.optString("aspect_ratio").takeIf { it in setOf("9:16", "4:5", "1:1", "16:9") },
                contentKind = local.contentKind ?: obj.optString("content_kind").takeIf { it.isNotBlank() },
                layout = obj.optString("layout").takeIf { it in setOf("stacked", "facetrack", "center") },
                captionPreset = local.captionPreset ?: obj.optString("captions").takeIf { it in setOf("off", "bold", "punch", "clean", "comic") },
                captionPosition = obj.optString("caption_position").takeIf { it in setOf("top", "middle", "bottom") },
                captionSize = obj.optString("caption_size").takeIf { it in setOf("s", "m", "l", "xl") },
                cutPauses = local.cutPauses ?: if (obj.has("cut_pauses")) obj.optBoolean("cut_pauses") else null,
                punchIns = local.punchIns ?: if (obj.has("punch_ins")) obj.optBoolean("punch_ins") else null,
                emoji = local.emoji ?: if (obj.has("emoji")) obj.optBoolean("emoji") else null,
                titleOnScreen = local.titleOnScreen ?: if (obj.has("title_on_screen")) obj.optBoolean("title_on_screen") else null,
                hookLine = local.hookLine ?: if (obj.has("hook_line")) obj.optBoolean("hook_line") else null,
                reply = obj.optString("reply").ifBlank { local.reply }
            )
        } catch (_: Exception) {
            local
        }
    }

    fun stripCodeFences(raw: String): String {
        val trimmed = raw.trim()
        val unfenced = if (trimmed.startsWith("```")) {
            trimmed.substringAfter('\n', trimmed.removePrefix("```"))
                .substringBeforeLast("```")
                .trim()
        } else trimmed
        val firstBrace = unfenced.indexOf('{')
        val lastBrace = unfenced.lastIndexOf('}')
        return if (firstBrace >= 0 && lastBrace > firstBrace) {
            unfenced.substring(firstBrace, lastBrace + 1).trim()
        } else {
            unfenced
        }
    }
}
