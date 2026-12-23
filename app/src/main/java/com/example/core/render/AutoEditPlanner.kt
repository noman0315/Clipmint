package com.example.core.render

import com.example.core.media.TranscriptWord

data class TimeWindow(val startSec: Double, val endSec: Double)

data class SfxCue(val timeSec: Double, val kind: String) // "whoosh", "pop", "ding"

/**
 * Pure-Kotlin auto-editing planner implementing pause/filler cutting,
 * punch-in zoom timing, SFX cue placement, and Appendix B emoji triggers.
 */
object AutoEditPlanner {

    private val FILLER_WORDS = setOf(
        "um", "umm", "uh", "uhh", "er", "err", "ah", "ahh", "hmm", "hm"
    )

    private val EMOJI_RULES: List<Pair<Set<String>, String>> = listOf(
        setOf("fire", "lit", "insane", "viral", "blazing", "hot", "boom") to "🔥",
        setOf("money", "cash", "dollar", "dollars", "rich", "profit", "income", "million", "billion") to "💰",
        setOf("shock", "shocked", "omg", "crazy", "wild", "unbelievable", "wtf", "wow", "whoa") to "😱",
        setOf("laugh", "funny", "lol", "hilarious", "joke", "comedy", "haha") to "😂",
        setOf("win", "won", "winner", "best", "champion", "crown", "trophy", "goal", "pro") to "🏆",
        setOf("danger", "warning", "stop", "mistake", "fail", "wrong", "never", "scam", "rage", "angry") to "⚠️",
        setOf("love", "heart", "amazing", "awesome", "favorite", "like") to "❤️",
        setOf("brain", "smart", "idea", "mind", "secret", "hack", "genius", "think", "code", "ai") to "🧠",
        setOf("fast", "speed", "rocket", "boost", "grow", "explode", "skyrocket") to "🚀",
        setOf("hundred", "perfect", "true", "facts", "exactly", "definitely") to "💯",
        setOf("dead", "skull", "rip", "killed", "destroyed", "noob") to "💀",
        setOf("time", "clock", "minute", "second", "hours", "today", "now") to "⏰",
        setOf("music", "song", "beat", "sing", "audio") to "🎵",
        setOf("game", "gaming", "clutch", "headshot", "level", "boss", "stream", "live") to "🎮",
        setOf("pc", "computer", "screen", "laptop", "setup", "desk") to "💻",
        setOf("sad", "cry", "crying", "hurt", "sorry", "lost") to "😢",
        setOf("subscribe", "follow", "bell", "channel") to "🔔",
        setOf("bro", "bhai", "dude", "man", "guys") to "🙌",
        setOf("clap", "bravo", "respect", "legend", "epic") to "👏"
    )

    fun emojiForWord(rawWord: String): String? {
        val clean = rawWord.lowercase().replace(Regex("[^a-z]"), "")
        if (clean.length < 3) return null
        for ((keywords, emoji) in EMOJI_RULES) {
            if (clean in keywords) return emoji
        }
        return null
    }

    fun isFillerWord(rawWord: String): Boolean {
        val clean = rawWord.lowercase().replace(Regex("[^a-z]"), "")
        return clean in FILLER_WORDS
    }

    /**
     * Computes kept relative time segments inside [0, durationSeconds] when pause or filler cutting is enabled.
     * Caps output to maxSegments so FFmpeg filter graphs stay compact and fast on mobile devices.
     */
    fun buildKeptSegments(
        words: List<TranscriptWord>,
        clipStartSeconds: Double,
        clipDurationSeconds: Double,
        cutPauses: Boolean,
        cutFillers: Boolean,
        pauseThresholdSec: Double = 0.65,
        padSec: Double = 0.12,
        maxSegments: Int = 10
    ): List<TimeWindow> {
        if ((!cutPauses && !cutFillers) || words.isEmpty()) {
            return listOf(TimeWindow(0.0, clipDurationSeconds))
        }

        val filtered = words.mapNotNull { w ->
            val relStart = w.start - clipStartSeconds
            val relEnd = w.end - clipStartSeconds
            if (relEnd <= 0.0 || relStart >= clipDurationSeconds) return@mapNotNull null
            if (cutFillers && isFillerWord(w.word)) return@mapNotNull null
            TimeWindow(
                startSec = (relStart - padSec).coerceIn(0.0, clipDurationSeconds),
                endSec = (relEnd + padSec).coerceIn(0.0, clipDurationSeconds)
            )
        }.sortedBy { it.startSec }

        if (filtered.isEmpty()) return listOf(TimeWindow(0.0, clipDurationSeconds))

        val merged = mutableListOf<TimeWindow>()
        for (seg in filtered) {
            val prev = merged.lastOrNull()
            if (prev == null) {
                merged.add(seg)
            } else {
                val gap = seg.startSec - prev.endSec
                if (!cutPauses || gap <= pauseThresholdSec) {
                    merged[merged.lastIndex] = TimeWindow(prev.startSec, maxOf(prev.endSec, seg.endSec))
                } else {
                    merged.add(seg)
                }
            }
        }

        // Keep at most maxSegments by merging the smallest gaps if needed
        while (merged.size > maxSegments) {
            var minGapIdx = 0
            var minGap = Double.MAX_VALUE
            for (i in 0 until merged.size - 1) {
                val gap = merged[i + 1].startSec - merged[i].endSec
                if (gap < minGap) {
                    minGap = gap
                    minGapIdx = i
                }
            }
            val a = merged[minGapIdx]
            val b = merged[minGapIdx + 1]
            merged[minGapIdx] = TimeWindow(a.startSec, b.endSec)
            merged.removeAt(minGapIdx + 1)
        }

        val valid = merged.filter { it.endSec - it.startSec >= 0.25 }
        return if (valid.isNotEmpty()) valid else listOf(TimeWindow(0.0, clipDurationSeconds))
    }

    /**
     * Generates periodic 1.14x punch-in zoom windows for high retention.
     */
    fun buildPunchInWindows(durationSeconds: Double): List<TimeWindow> {
        if (durationSeconds < 6.0) return emptyList()
        val windows = mutableListOf<TimeWindow>()
        var t = 4.5
        while (t + 2.2 < durationSeconds) {
            windows.add(TimeWindow(t, (t + 2.4).coerceAtMost(durationSeconds)))
            t += 7.0
        }
        return windows.take(8)
    }

    /**
     * Prefers 1.14x punch-in zoom windows around emphasised words (exclamations,
     * numbers, emoji keywords, or stressed terms), falling back to periodic windows.
     */
    fun buildPunchInWindowsForWords(
        words: List<TranscriptWord>,
        clipStartSeconds: Double,
        clipDurationSeconds: Double,
        effectiveDuration: Double,
        keptSegments: List<TimeWindow>? = null
    ): List<TimeWindow> {
        if (effectiveDuration < 5.0) return emptyList()
        if (words.isEmpty()) return buildPunchInWindows(effectiveDuration)

        fun remapTime(relTime: Double): Double? {
            if (keptSegments.isNullOrEmpty()) return relTime.coerceIn(0.0, effectiveDuration)
            var acc = 0.0
            for (seg in keptSegments) {
                if (relTime >= seg.startSec && relTime <= seg.endSec) {
                    return acc + (relTime - seg.startSec)
                }
                acc += (seg.endSec - seg.startSec)
            }
            return null
        }

        val candidates = mutableListOf<Double>()
        for (w in words) {
            val raw = w.word.trim()
            if (raw.isBlank()) continue
            val cleanAlpha = raw.replace(Regex("[^a-zA-Z]"), "")
            val isEmphasis = raw.contains('!') ||
                raw.contains('?') ||
                (cleanAlpha.length >= 4 && cleanAlpha == cleanAlpha.uppercase()) ||
                raw.any { it.isDigit() } ||
                emojiForWord(raw) != null
            if (!isEmphasis) continue
            val relStart = (w.start - clipStartSeconds).coerceIn(0.0, clipDurationSeconds)
            val mapped = remapTime(relStart) ?: continue
            if (mapped >= 2.0 && mapped + 1.8 <= effectiveDuration) {
                candidates.add(mapped)
            }
        }
        val windows = mutableListOf<TimeWindow>()
        var lastEnd = -10.0
        for (t in candidates.sorted()) {
            if (t < lastEnd + 3.2) continue
            val start = (t - 0.15).coerceAtLeast(1.5)
            val end = (start + 2.2).coerceAtMost(effectiveDuration)
            if (end - start >= 1.2) {
                windows.add(TimeWindow(start, end))
                lastEnd = end
            }
            if (windows.size >= 6) break
        }
        return if (windows.isNotEmpty()) windows else buildPunchInWindows(effectiveDuration)
    }

    private val BROLL_STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "have", "what", "when",
        "where", "will", "your", "into", "about", "just", "like", "very", "how", "why",
        "best", "top", "clip", "highlight", "moment", "most", "insane", "crazy", "viral"
    )

    fun deriveBRollQuery(title: String): String {
        val tokens = title.lowercase()
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .split(Regex("\\s+"))
            .filter { it.length >= 3 && it !in BROLL_STOP_WORDS }
            .distinct()
            .take(2)
        return if (tokens.isNotEmpty()) tokens.joinToString(" ") else "lifestyle"
    }

    /**
     * Builds subtle SFX cues aligned with opener, punch-ins, and emoji hits.
     */
    fun buildSfxCues(
        durationSeconds: Double,
        punchIns: List<TimeWindow>,
        replayOpener: Boolean,
        hasEmojiHit: Boolean
    ): List<SfxCue> {
        val cues = mutableListOf<SfxCue>()
        if (replayOpener) {
            cues.add(SfxCue(0.05, "whoosh"))
            cues.add(SfxCue(2.0, "whoosh"))
        }
        punchIns.take(4).forEachIndexed { idx, w ->
            cues.add(SfxCue(w.startSec, if (idx % 2 == 0) "pop" else "whoosh"))
        }
        if (hasEmojiHit && durationSeconds > 3.0) {
            cues.add(SfxCue(1.6, "ding"))
        }
        return cues.filter { it.timeSec in 0.0..durationSeconds }.take(5)
    }
}
