package com.example.core.render

import com.example.core.media.TranscriptWord
import kotlin.math.max

/**
 * Adjusts a clip's ending timestamp so it finishes on a completed sentence
 * instead of cutting mid-thought or mid-word.
 *
 * Rules:
 * 1. If a sentence-ending word finishes within +2.0s after the requested end, extend to it.
 * 2. Otherwise (finishing takes > 2.0s), step back to the previous completed sentence
 *    as long as the remaining clip stays usable (>= minKeepDuration).
 * 3. If punctuation is absent, snap to a word boundary so no word is ever cut in half.
 */
object ClipBoundarySnapper {

    private const val END_PAD_SECONDS = 0.15
    private const val ALREADY_COMPLETE_TOLERANCE_SEC = 0.18
    private const val TRAILING_WRAPPERS = "\"'”’)]}"

    fun isSentenceEndingWord(rawWord: String): Boolean {
        val trimmed = rawWord.trim().trimEnd { it in TRAILING_WRAPPERS }
        if (trimmed.isEmpty()) return false
        val last = trimmed.last()
        return last == '.' || last == '!' || last == '?' || last == '।' || last == '۔' || last == '…'
    }

    fun snapEndToSentence(
        words: List<TranscriptWord>,
        clipStartSeconds: Double,
        requestedEndSeconds: Double,
        sourceDurationSeconds: Double,
        lookAheadMaxSeconds: Double = 2.0
    ): Double {
        val safeMax = if (sourceDurationSeconds > 0.5) sourceDurationSeconds else Double.MAX_VALUE
        val clampedReq = requestedEndSeconds.coerceIn(clipStartSeconds + 0.8, safeMax)
        if (words.isEmpty()) return clampedReq

        val sorted = words
            .filter { it.end > clipStartSeconds + 0.2 && it.start <= clampedReq + lookAheadMaxSeconds + 0.5 }
            .sortedBy { it.start }
        if (sorted.isEmpty()) return clampedReq

        val reqDuration = (clampedReq - clipStartSeconds).coerceAtLeast(1.0)
        val minKeepDuration = max(3.0, reqDuration * 0.45).coerceAtMost(reqDuration)
        val minAllowedEnd = clipStartSeconds + minKeepDuration

        // 1. Check if a sentence-ending word already finishes right at or within +lookAheadMaxSeconds
        val forwardSentenceEnd = sorted.firstOrNull { w ->
            isSentenceEndingWord(w.word) &&
                w.end >= (clampedReq - ALREADY_COMPLETE_TOLERANCE_SEC) &&
                w.end <= (clampedReq + lookAheadMaxSeconds) &&
                w.end <= safeMax
        }
        if (forwardSentenceEnd != null) {
            return (forwardSentenceEnd.end + END_PAD_SECONDS)
                .coerceAtLeast(clipStartSeconds + 0.8)
                .coerceAtMost(safeMax)
        }

        // 2. Finishing the current sentence takes > 2.0s -> step back to the previous completed sentence
        val backwardSentenceEnd = sorted.lastOrNull { w ->
            isSentenceEndingWord(w.word) &&
                w.end < clampedReq &&
                w.end >= minAllowedEnd
        }
        if (backwardSentenceEnd != null) {
            return (backwardSentenceEnd.end + END_PAD_SECONDS)
                .coerceAtLeast(clipStartSeconds + 0.8)
                .coerceAtMost(safeMax)
        }

        // 3. No sentence punctuation nearby -> never cut mid-word
        val splitWord = sorted.firstOrNull { w ->
            w.start < clampedReq - 0.05 && w.end > clampedReq + 0.05
        }
        if (splitWord != null) {
            val remainingInWord = splitWord.end - clampedReq
            if (remainingInWord <= 0.65 && splitWord.end <= safeMax) {
                return (splitWord.end + 0.12).coerceAtMost(safeMax)
            }
            val prevWord = sorted.lastOrNull { it.end <= splitWord.start + 0.05 && it.end >= minAllowedEnd }
            if (prevWord != null) {
                return (prevWord.end + 0.12).coerceAtMost(safeMax)
            }
            return (splitWord.end + 0.12).coerceAtMost(safeMax)
        }

        return clampedReq
    }
}
