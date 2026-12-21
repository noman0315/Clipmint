package com.example.core.ranking

import android.content.Context
import com.example.core.media.SceneAnalysisResult
import com.example.core.media.SceneDetector
import com.example.core.media.TranscriptChunkResult
import com.example.core.network.LlmClient
import com.example.data.local.ClipEntity
import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.max
import kotlin.math.min

data class RankedHighlight(
    val rank: Int,
    val title: String,
    val startSeconds: Double,
    val endSeconds: Double,
    val finalScore: Int,
    val hookScore: Int,
    val momentScore: Int,
    val lookScore: Int,
    val energyScore: Int,
    val paceScore: Int,
    val chatScore: Int? = null,
    val grade: String,
    val reason: String,
    val firstLine: String,
    val onScreen: String
)

object HighlightRanker {
    private const val HOOK_WEIGHT = 0.40
    private const val MODEL_WEIGHT = 0.62
    private const val SIGNAL_WEIGHT = 0.38
    private const val OVERLAP_FRACTION_LIMIT = 0.25
    private const val OVERLAP_SECONDS_LIMIT = 6.0

    private val reactionKeywords = setOf(
        "oh", "god", "whoa", "wow", "insane", "crazy", "wild", "secret", "mistake",
        "never", "wrong", "wait", "laugh", "haha", "scared", "dead", "win", "clutch",
        "shocking", "unbelievable", "stop", "listen", "truth", "hack", "tip", "finally"
    )

    fun gradeForScore(score: Int): String = when {
        score >= 85 -> "Top pick"
        score >= 70 -> "Strong"
        score >= 55 -> "Worth a look"
        else -> "Long shot"
    }

    suspend fun rankTranscript(
        settings: AppSettings,
        runDir: File,
        runId: Long,
        videoTitle: String,
        transcript: TranscriptChunkResult,
        userPrompt: String,
        parsedOptions: ParsedPromptOptions,
        explicitKind: String? = null,
        context: Context? = null,
        sourceVideoFile: File? = null,
        onProgress: (String) -> Unit
    ): Result<List<RankedHighlight>> = withContext(Dispatchers.IO) {
        try {
        val sceneAnalysis: SceneAnalysisResult? = if (context != null && sourceVideoFile != null && sourceVideoFile.exists()) {
            val audioFile = File(runDir, "audio.flac").takeIf { it.exists() }
            SceneDetector.analyze(
                context = context,
                videoFile = sourceVideoFile,
                runDir = runDir,
                audioFile = audioFile,
                processId = "rank_scene_$runId",
                onProgress = onProgress
            )
        } else null

        val totalDuration = max(
            sceneAnalysis?.durationSeconds ?: 0.0,
            transcript.segments.lastOrNull()?.end
                ?: transcript.words.lastOrNull()?.end
                ?: 0.0
        )

        // Exact range request skips LLM ranking completely
        val exact = parsedOptions.exactRange
        if (exact != null) {
            val start = exact.startSeconds.coerceIn(0.0, max(0.0, totalDuration - 1.0))
            val end = exact.endSeconds.coerceIn(start + 1.0, max(start + 1.0, totalDuration))
            val single = RankedHighlight(
                rank = 1,
                title = "Exact cut ${PromptParser.formatSeconds(start)}–${PromptParser.formatSeconds(end)}",
                startSeconds = start,
                endSeconds = end,
                finalScore = 100,
                hookScore = 100,
                momentScore = 100,
                lookScore = 80,
                energyScore = 80,
                paceScore = 80,
                grade = "Top pick",
                reason = "Requested exact time range cut.",
                firstLine = "",
                onScreen = ""
            )
            saveHighlightsCheckpoint(File(runDir, "highlights.json"), listOf(single))
            return@withContext Result.success(listOf(single))
        }

        val targetMinSec = parsedOptions.minClipSeconds?.toDouble()
        val targetMaxSec = parsedOptions.maxClipSeconds?.toDouble()
        val hasExplicitDuration = targetMinSec != null && targetMaxSec != null && targetMaxSec >= targetMinSec

        if (transcript.text.isBlank()) {
            if (sceneAnalysis != null && sceneAnalysis.durationSeconds >= 3.0) {
                val fallbackWindows = SceneDetector.buildSceneFallbackWindows(
                    analysis = sceneAnalysis,
                    targetCount = parsedOptions.numClips ?: autoClipCount(totalDuration),
                    minSeconds = targetMinSec ?: 10.0,
                    maxSeconds = targetMaxSec ?: 15.0
                )
                if (fallbackWindows.isNotEmpty()) {
                    val visualClips = fallbackWindows.mapIndexed { idx, (s, e) ->
                        val vScore = sceneAnalysis.visualActivityScore(s, e)
                        RankedHighlight(
                            rank = idx + 1,
                            title = "Scene highlight #${idx + 1}",
                            startSeconds = s,
                            endSeconds = e,
                            finalScore = vScore,
                            hookScore = vScore,
                            momentScore = vScore,
                            lookScore = vScore,
                            energyScore = 65,
                            paceScore = 65,
                            grade = gradeForScore(vScore),
                            reason = "Picked from visual scene cuts (little or no speech detected).",
                            firstLine = "",
                            onScreen = "Detected scene transition"
                        )
                    }
                    saveHighlightsCheckpoint(File(runDir, "highlights.json"), visualClips)
                    return@withContext Result.success(visualClips)
                }
            }
            return@withContext Result.failure(IllegalStateException("Transcript is empty."))
        }

        // 1. Detect content type locally from title + transcript (saves 1 full LLM API call per run to avoid 429/503)
        var contentType = explicitKind ?: parsedOptions.contentKind ?: "other"
        val density = if (transcript.words.size > 0 && totalDuration > 0.0) {
            val wps = transcript.words.size / totalDuration
            when {
                wps >= 2.8 -> "high"
                wps >= 1.7 -> "medium"
                else -> "low"
            }
        } else "medium"
        if (contentType == "other" || contentType == "auto") {
            contentType = detectContentTypeLocally(videoTitle, buildSample(transcript))
        }

        // 2. Chunk transcript if > 30 minutes
        val targetClipCount = parsedOptions.numClips ?: autoClipCount(totalDuration)
        val rankingDir = File(runDir, "ranking").apply { mkdirs() }
        val chunkSec = (settings.chunkMinutes.coerceIn(3, 60) * 60.0)
        val overlapSec = settings.chunkOverlapSeconds.coerceIn(0, 180).toDouble()
        val chunks = if (totalDuration > 1800.0) {
            sliceTranscriptChunks(transcript, chunkSec, overlapSec)
        } else {
            listOf(0.0 to transcript.segments)
        }

        val maxParallel = 1
        val semaphore = Semaphore(maxParallel)
        val perChunkCount = max(2, (targetClipCount.toDouble() / max(1, chunks.size)).toInt() + 2)
        val durationRule = if (hasExplicitDuration) {
            val lo = targetMinSec!!.toInt()
            val hi = targetMaxSec!!.toInt()
            "HARD DURATION REQUIREMENT: EVERY clip MUST be strictly between $lo and $hi seconds long (end_time - start_time). Do NOT exceed ${hi}s or go below ${lo}s."
        } else {
            ClipMintPrompts.DEFAULT_DURATION_RULE
        }

        val hasSceneCuts = sceneAnalysis != null && sceneAnalysis.sceneCuts.isNotEmpty()
        val systemPrompt = ClipMintPrompts.buildHighlightSystemPrompt(
            contentType = contentType,
            density = density,
            numClipsInstruction = "Return EXACTLY $perChunkCount distinct, non-overlapping highlights spread across this transcript section (do not return fewer unless the section is shorter than 20 seconds).",
            durationRule = durationRule,
            userBrief = userPrompt,
            includeSceneNote = hasSceneCuts
        )

        onProgress("Ranking ${chunks.size} transcript section(s) ($contentType)...")
        val lastErrorRef = java.util.concurrent.atomic.AtomicReference<String?>(null)

        val rawCandidates = coroutineScope {
            chunks.mapIndexed { idx, (_, segs) ->
                async {
                    semaphore.withPermit {
                        val cpFile = File(rankingDir, String.format("chunk_%03d.json", idx))
                        if (cpFile.exists() && cpFile.length() in 11L..2_000_000L) {
                            try {
                                val cached = parseHighlightsJson(cpFile.readText())
                                if (cached.isNotEmpty()) return@withPermit cached
                            } catch (_: Throwable) {
                                // Ignore corrupt checkpoint and re-rank
                            }
                        }
                        val formatted = SceneDetector.annotateTranscriptSegments(segs, sceneAnalysis, maxChars = 18_000)

                        val res = LlmClient.generateText(
                            settings = settings,
                            systemPrompt = systemPrompt,
                            userPrompt = "Video title: $videoTitle\n\nTranscript:\n$formatted",
                            temperature = 0.35,
                            onStatus = onProgress
                        )
                        val jsonText = res.getOrElse { err ->
                            lastErrorRef.compareAndSet(null, err.message ?: "LLM request failed")
                            return@withPermit emptyList()
                        }.text
                        val cleaned = PromptParser.stripCodeFences(jsonText)
                        val parsed = parseHighlightsJson(cleaned)
                        if (parsed.isNotEmpty()) {
                            try { cpFile.writeText(cleaned) } catch (_: Throwable) {}
                        } else {
                            lastErrorRef.compareAndSet(
                                null,
                                if (transcript.words.size < 20) {
                                    "Transcript only has ${transcript.words.size} word(s) — AI found no highlight to clip. Try a real speaking video or type an exact range like 'cut 0:00 to 0:10'."
                                } else {
                                    "AI returned empty or invalid JSON: ${cleaned.take(120)}"
                                }
                            )
                        }
                        parsed
                    }
                }
            }.awaitAll().flatten()
        }

        if (rawCandidates.isEmpty()) {
            // Fallback to scene-cut windows when LLM fails on visual-heavy / sparse-speech videos
            if (sceneAnalysis != null && sceneAnalysis.durationSeconds >= 3.0 && transcript.words.size < 40) {
                val fallbackWindows = SceneDetector.buildSceneFallbackWindows(
                    analysis = sceneAnalysis,
                    targetCount = targetClipCount,
                    minSeconds = targetMinSec ?: 10.0,
                    maxSeconds = targetMaxSec ?: 15.0
                )
                if (fallbackWindows.isNotEmpty()) {
                    val visualClips = fallbackWindows.mapIndexed { idx, (s, e) ->
                        val vScore = sceneAnalysis.visualActivityScore(s, e)
                        RankedHighlight(
                            rank = idx + 1,
                            title = "Visual moment #${idx + 1}",
                            startSeconds = s,
                            endSeconds = e,
                            finalScore = vScore,
                            hookScore = vScore,
                            momentScore = vScore,
                            lookScore = vScore,
                            energyScore = 65,
                            paceScore = 65,
                            grade = gradeForScore(vScore),
                            reason = "Picked from visual scene cuts.",
                            firstLine = "",
                            onScreen = "Scene transition"
                        )
                    }
                    saveHighlightsCheckpoint(File(runDir, "highlights.json"), visualClips)
                    return@withContext Result.success(visualClips)
                }
            }
            val detail = lastErrorRef.get()
                ?: "AI did not return valid highlight candidates. Check your API key or model ID."
            return@withContext Result.failure(IllegalStateException(detail))
        }

        // 3. Snap boundaries to words + scene cuts, strictly enforce requested duration, combine scores
        val scored = rawCandidates.map { cand ->
            val wordStart = snapStartToWord(cand.firstLine, cand.startSeconds, transcript)
            val sceneAwareStart = sceneAnalysis?.nearestCut(wordStart, maxDelta = 0.7)
                ?: sceneAnalysis?.nearestSilenceEnd(wordStart, maxDelta = 0.6)
                ?: wordStart
            val snappedStart = sceneAwareStart.coerceIn(0.0, max(0.0, totalDuration - 1.0))

            val rawEnd = snapEndToSentence(cand.endSeconds, snappedStart, transcript, totalDuration)
            val (finalStart, finalEnd) = if (hasExplicitDuration) {
                enforceDurationBounds(
                    start = snappedStart,
                    end = rawEnd,
                    minSeconds = targetMinSec!!,
                    maxSeconds = targetMaxSec!!,
                    totalDuration = totalDuration,
                    sceneAnalysis = sceneAnalysis,
                    transcript = transcript
                )
            } else {
                val sceneEnd = sceneAnalysis?.nearestCut(rawEnd, maxDelta = 0.8)
                    ?.takeIf { it - snappedStart >= 4.0 }
                    ?: rawEnd
                val safeEndLow = min(max(totalDuration, 0.0), snappedStart + 4.0)
                val safeEndHigh = max(safeEndLow, totalDuration)
                snappedStart to safeFinite(sceneEnd, safeEndLow).coerceIn(safeEndLow, safeEndHigh)
            }
            val duration = (finalEnd - finalStart).coerceAtLeast(1.0)

            val sliceWords = transcript.words.filter { it.start >= finalStart && it.end <= finalEnd }
            val kwScore = keywordDensityScore(sliceWords.map { it.word })
            val paceWps = sliceWords.size / duration
            val paceScore = ((paceWps / 3.4) * 100.0).toInt().coerceIn(25, 100)
            val silenceScore = silenceGapBeforePeakScore(finalStart, transcript)
            val visualScore = sceneAnalysis?.visualActivityScore(finalStart, finalEnd)
                ?: if (cand.onScreen.isNotBlank()) 75 else 60
            val energyScore = ((kwScore * 0.5) + (paceScore * 0.3) + (visualScore * 0.2)).toInt().coerceIn(0, 100)

            val modelCombined = (cand.score * (1.0 - HOOK_WEIGHT)) + (cand.hookScore * HOOK_WEIGHT)
            val signalScore = if (sceneAnalysis != null && sceneAnalysis.sceneCuts.isNotEmpty()) {
                (kwScore * 0.30) + (paceScore * 0.25) + (silenceScore * 0.15) + (visualScore * 0.30)
            } else {
                (kwScore * 0.45) + (paceScore * 0.35) + (silenceScore * 0.20)
            }
            val finalScore = ((modelCombined * MODEL_WEIGHT) + (signalScore * SIGNAL_WEIGHT))
                .toInt().coerceIn(0, 100)

            RankedHighlight(
                rank = 0,
                title = cand.title.ifBlank { "Highlight moment" },
                startSeconds = finalStart,
                endSeconds = finalEnd,
                finalScore = finalScore,
                hookScore = cand.hookScore.coerceIn(0, 100),
                momentScore = cand.score.coerceIn(0, 100),
                lookScore = visualScore,
                energyScore = energyScore,
                paceScore = paceScore,
                grade = gradeForScore(finalScore),
                reason = cand.reason.ifBlank { "Strong self-contained moment." },
                firstLine = cand.firstLine,
                onScreen = cand.onScreen
            )
        }.sortedByDescending { it.finalScore }

        // 4. Deduplicate overlapping clips (>25% or >6s), then relax / fill so user gets requested count
        val dedupedList = deduplicate(scored).toMutableList()
        if (dedupedList.size < targetClipCount) {
            // Second pass: keep additional LLM candidates with slightly looser overlap tolerance
            for (cand in scored) {
                if (dedupedList.size >= targetClipCount) break
                val alreadyIn = dedupedList.any {
                    kotlin.math.abs(it.startSeconds - cand.startSeconds) < 1.5 &&
                        kotlin.math.abs(it.endSeconds - cand.endSeconds) < 1.5
                }
                if (alreadyIn) continue
                val candDur = (cand.endSeconds - cand.startSeconds).coerceAtLeast(0.1)
                val heavyOverlap = dedupedList.any { ex ->
                    val exDur = (ex.endSeconds - ex.startSeconds).coerceAtLeast(0.1)
                    val overlap = min(ex.endSeconds, cand.endSeconds) - max(ex.startSeconds, cand.startSeconds)
                    overlap > 10.0 || (overlap > 0 && overlap / min(candDur, exDur) > 0.45)
                }
                if (!heavyOverlap) dedupedList.add(cand)
            }
        }
        if (dedupedList.size < targetClipCount && totalDuration >= 12.0) {
            // Third pass: pad with non-overlapping scene-cut or evenly-spaced windows respecting duration bounds
            val padMin = targetMinSec ?: min(12.0, totalDuration)
            val padMax = targetMaxSec ?: min(25.0, totalDuration)
            val fallbackSrc = sceneAnalysis ?: SceneAnalysisResult(totalDuration, emptyList(), emptyList())
            val candidates = SceneDetector.buildSceneFallbackWindows(
                analysis = fallbackSrc,
                targetCount = targetClipCount * 2,
                minSeconds = padMin,
                maxSeconds = padMax
            )
            for ((ws, we) in candidates) {
                if (dedupedList.size >= targetClipCount) break
                val overlapsExisting = dedupedList.any { ex ->
                    val overlap = min(ex.endSeconds, we) - max(ex.startSeconds, ws)
                    overlap > 3.0
                }
                if (overlapsExisting) continue
                val vScore = sceneAnalysis?.visualActivityScore(ws, we) ?: 62
                dedupedList.add(
                    RankedHighlight(
                        rank = 0,
                        title = "Highlight ${PromptParser.formatSeconds(ws)}–${PromptParser.formatSeconds(we)}",
                        startSeconds = ws,
                        endSeconds = we,
                        finalScore = vScore.coerceIn(45, 72),
                        hookScore = vScore.coerceIn(45, 72),
                        momentScore = 58,
                        lookScore = vScore,
                        energyScore = 60,
                        paceScore = 60,
                        grade = gradeForScore(vScore.coerceIn(45, 72)),
                        reason = "Additional highlight added from scene/timing coverage to match requested clip count.",
                        firstLine = "",
                        onScreen = if (sceneAnalysis != null) "Scene transition" else ""
                    )
                )
            }
        }

        val deduped = dedupedList
            .sortedByDescending { it.finalScore }
            .take(targetClipCount)
            .mapIndexed { idx, h -> h.copy(rank = idx + 1) }

        saveHighlightsCheckpoint(File(runDir, "highlights.json"), deduped)
        Result.success(deduped)
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("Ranking failed (${t.javaClass.simpleName}): ${t.message ?: "unknown error"}"))
        }
    }

    fun toClipEntities(runId: Long, highlights: List<RankedHighlight>): List<ClipEntity> =
        highlights.map { h ->
            val st = safeFinite(h.startSeconds, 0.0).coerceAtLeast(0.0)
            val en = safeFinite(h.endSeconds, st + 1.0).coerceAtLeast(st + 0.5)
            ClipEntity(
                runId = runId,
                rank = h.rank,
                title = h.title.ifBlank { "Highlight #${h.rank}" },
                filePath = "",
                startSeconds = st,
                endSeconds = en,
                finalScore = h.finalScore.coerceIn(0, 100),
                hookScore = h.hookScore.coerceIn(0, 100),
                momentScore = h.momentScore.coerceIn(0, 100),
                lookScore = h.lookScore.coerceIn(0, 100),
                energyScore = h.energyScore.coerceIn(0, 100),
                paceScore = h.paceScore.coerceIn(0, 100),
                chatScore = h.chatScore,
                reason = h.reason,
                layout = "auto"
            )
        }

    fun autoClipCount(durationSeconds: Double): Int {
        val count = (durationSeconds / 240.0).toInt()
        return count.coerceIn(3, 100)
    }

    fun snapStartToWord(
        firstLine: String,
        approxStart: Double,
        transcript: TranscriptChunkResult
    ): Double {
        if (transcript.words.isEmpty()) return approxStart.coerceAtLeast(0.0)
        val needle = firstLine.lowercase().split(Regex("\\s+")).filter { it.length >= 2 }.take(3)
        if (needle.isNotEmpty()) {
            val matchIdx = transcript.words.indices.firstOrNull { idx ->
                val w = transcript.words[idx]
                kotlin.math.abs(w.start - approxStart) <= 8.0 &&
                    w.word.lowercase().contains(needle.first())
            }
            if (matchIdx != null) {
                return (transcript.words[matchIdx].start - 0.35).coerceAtLeast(0.0)
            }
        }
        val nearest = transcript.words.minByOrNull { kotlin.math.abs(it.start - approxStart) }
        return if (nearest != null && kotlin.math.abs(nearest.start - approxStart) <= 0.4) {
            nearest.start
        } else approxStart.coerceAtLeast(0.0)
    }

    fun snapEndToSentence(
        approxEnd: Double,
        startSeconds: Double,
        transcript: TranscriptChunkResult,
        maxDuration: Double
    ): Double {
        val clampedEnd = approxEnd.coerceIn(startSeconds + 4.0, max(startSeconds + 4.0, maxDuration))
        val sentenceEnd = transcript.words
            .filter { it.end >= clampedEnd - 1.5 && it.end <= clampedEnd + 2.5 }
            .firstOrNull { it.word.endsWith(".") || it.word.endsWith("!") || it.word.endsWith("?") }
        return (sentenceEnd?.end ?: clampedEnd).coerceAtMost(max(startSeconds + 4.0, maxDuration))
    }

    /**
     * Strictly keeps a clip inside [minSeconds, maxSeconds], preferring clean
     * scene cuts, silence boundaries, or sentence endings within that exact window.
     */
    fun enforceDurationBounds(
        start: Double,
        end: Double,
        minSeconds: Double,
        maxSeconds: Double,
        totalDuration: Double,
        sceneAnalysis: SceneAnalysisResult? = null,
        transcript: TranscriptChunkResult? = null
    ): Pair<Double, Double> {
        val safeTotal = max(safeFinite(totalDuration, 1.0), 1.0)
        val safeMin = safeFinite(minSeconds, 1.0).coerceIn(1.0, safeTotal)
        val safeMax = safeFinite(maxSeconds, safeMin).coerceIn(safeMin, safeTotal)
        val clampedStart = safeFinite(start, 0.0).coerceIn(0.0, max(0.0, safeTotal - safeMin))
        val curDur = (safeFinite(end, clampedStart + safeMin) - clampedStart).coerceAtLeast(0.0)
        if (curDur in safeMin..safeMax) return clampedStart to (clampedStart + curDur)

        val windowLow = clampedStart + safeMin
        val windowHigh = min(safeTotal, clampedStart + safeMax)

        // Prefer a scene cut inside the exact requested [min, max] window
        val cutEnd = sceneAnalysis?.sceneCuts
            ?.filter { it in windowLow..windowHigh }
            ?.minByOrNull { kotlin.math.abs(it - (clampedStart + (safeMin + safeMax) / 2.0)) }
        if (cutEnd != null) return clampedStart to cutEnd

        // Next prefer a sentence ending inside [min, max]
        val sentenceEnd = transcript?.words
            ?.filter { it.end in windowLow..windowHigh }
            ?.lastOrNull { it.word.endsWith(".") || it.word.endsWith("!") || it.word.endsWith("?") }
            ?.end
        if (sentenceEnd != null) return clampedStart to sentenceEnd

        // Next prefer a silence start inside [min, max]
        val silenceEnd = sceneAnalysis?.silences
            ?.map { it.start }
            ?.filter { it in windowLow..windowHigh }
            ?.lastOrNull()
        if (silenceEnd != null) return clampedStart to silenceEnd

        // Hard clamp into [min, max]
        val targetEnd = if (curDur > safeMax) {
            windowHigh
        } else {
            min(safeTotal, clampedStart + safeMin)
        }
        return clampedStart to targetEnd
    }

    fun deduplicate(sorted: List<RankedHighlight>): List<RankedHighlight> {
        val kept = mutableListOf<RankedHighlight>()
        for (cand in sorted) {
            val candDur = (cand.endSeconds - cand.startSeconds).coerceAtLeast(0.1)
            val overlaps = kept.any { existing ->
                val exDur = (existing.endSeconds - existing.startSeconds).coerceAtLeast(0.1)
                val overlap = min(existing.endSeconds, cand.endSeconds) - max(existing.startSeconds, cand.startSeconds)
                overlap > OVERLAP_SECONDS_LIMIT || (overlap > 0 && overlap / min(candDur, exDur) > OVERLAP_FRACTION_LIMIT)
            }
            if (!overlaps) kept.add(cand)
        }
        return kept
    }

    private fun keywordDensityScore(words: List<String>): Int {
        if (words.isEmpty()) return 40
        val hits = words.count { it.lowercase().trim(',', '.', '!', '?') in reactionKeywords }
        return (35 + hits * 15).coerceIn(20, 100)
    }

    private fun silenceGapBeforePeakScore(startSeconds: Double, transcript: TranscriptChunkResult): Int {
        val prevWord = transcript.words.lastOrNull { it.end <= startSeconds + 0.1 } ?: return 50
        val gap = (startSeconds - prevWord.end).coerceAtLeast(0.0)
        return when {
            gap >= 0.8 -> 85
            gap >= 0.4 -> 70
            else -> 50
        }
    }

    private fun detectContentTypeLocally(title: String, sample: String): String {
        val text = "$title $sample".lowercase()
        return when {
            listOf("podcast", "episode", "ep.", "interview", "guest", "host").any { text.contains(it) } -> "podcast"
            listOf("stream", "twitch", "chat", "gameplay", "gaming", "clutch", "valorant", "fortnite", "gta", "minecraft", "pubg", "bgmi", "cod").any { text.contains(it) } -> "stream"
            listOf("tutorial", "how to", "guide", "step by step", "learn", "tips", "hack").any { text.contains(it) } -> "tutorial"
            listOf("match", "goal", "highlights", "cricket", "football", "nba", "ufc", "sports").any { text.contains(it) } -> "sports"
            listOf("vlog", "day in", "travel", "trip", "morning routine").any { text.contains(it) } -> "vlog"
            else -> "other"
        }
    }

    private fun buildSample(transcript: TranscriptChunkResult): String {
        val segs = transcript.segments
        if (segs.size <= 15) return segs.joinToString(" ") { it.text }.take(3500)
        val start = segs.take(5).joinToString(" ") { it.text }
        val midIdx = segs.size / 2
        val middle = segs.subList(midIdx, min(midIdx + 5, segs.size)).joinToString(" ") { it.text }
        val end = segs.takeLast(5).joinToString(" ") { it.text }
        return "START: $start\n\nMIDDLE: $middle\n\nEND: $end".take(3500)
    }

    private fun sliceTranscriptChunks(
        transcript: TranscriptChunkResult,
        chunkSec: Double,
        overlapSec: Double
    ): List<Pair<Double, List<com.example.core.media.TranscriptSegment>>> {
        val total = transcript.segments.lastOrNull()?.end ?: return emptyList()
        val step = (chunkSec - overlapSec).coerceAtLeast(60.0)
        val result = mutableListOf<Pair<Double, List<com.example.core.media.TranscriptSegment>>>()
        var start = 0.0
        while (start < total) {
            val end = start + chunkSec
            val segs = transcript.segments.filter { it.end >= start && it.start <= end }
            if (segs.isNotEmpty()) result.add(start to segs)
            start += step
        }
        return result
    }

    private data class RawCandidate(
        val title: String,
        val startSeconds: Double,
        val endSeconds: Double,
        val score: Int,
        val hookScore: Int,
        val firstLine: String,
        val reason: String,
        val onScreen: String
    )

    private fun safeFinite(value: Double, fallback: Double): Double =
        if (value.isFinite()) value else fallback

    private fun safeDouble(obj: JSONObject, key: String, fallback: Double): Double {
        if (!obj.has(key) || obj.isNull(key)) return fallback
        val direct = obj.optDouble(key, Double.NaN)
        if (direct.isFinite()) return direct
        val rawStr = obj.optString(key, "").trim()
        if (rawStr.isEmpty()) return fallback
        PromptParser.parseTimestampToSeconds(rawStr)?.let { if (it.isFinite()) return it }
        return rawStr.replace(Regex("[^0-9.]"), "").toDoubleOrNull()?.takeIf { it.isFinite() } ?: fallback
    }

    private fun safeInt(obj: JSONObject, key: String, fallback: Int): Int {
        if (!obj.has(key) || obj.isNull(key)) return fallback
        val direct = obj.optDouble(key, Double.NaN)
        if (direct.isFinite()) return direct.toInt()
        return obj.optString(key, "").replace(Regex("[^0-9-]"), "").toIntOrNull() ?: fallback
    }

    private fun parseHighlightsJson(cleanedJson: String): List<RawCandidate> = try {
        val root = JSONObject(cleanedJson)
        val arr = root.optJSONArray("highlights") ?: return emptyList()
        buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val startSec = safeDouble(o, "start_time", 0.0).coerceAtLeast(0.0)
                val endSec = safeDouble(o, "end_time", startSec + 20.0).coerceAtLeast(startSec + 1.0)
                add(
                    RawCandidate(
                        title = o.optString("title", "Highlight").ifBlank { "Highlight" },
                        startSeconds = startSec,
                        endSeconds = endSec,
                        score = safeInt(o, "score", 60).coerceIn(0, 100),
                        hookScore = safeInt(o, "hook_score", 60).coerceIn(0, 100),
                        firstLine = o.optString("first_line", ""),
                        reason = o.optString("virality_reason", ""),
                        onScreen = o.optString("on_screen", "")
                    )
                )
            }
        }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun saveHighlightsCheckpoint(file: File, highlights: List<RankedHighlight>) {
        try {
            val arr = JSONArray()
            highlights.forEach { h ->
                arr.put(
                    JSONObject()
                        .put("rank", h.rank)
                        .put("title", h.title)
                        .put("start_seconds", safeFinite(h.startSeconds, 0.0))
                        .put("end_seconds", safeFinite(h.endSeconds, 1.0))
                        .put("final_score", h.finalScore)
                        .put("hook_score", h.hookScore)
                        .put("moment_score", h.momentScore)
                        .put("look_score", h.lookScore)
                        .put("energy_score", h.energyScore)
                        .put("pace_score", h.paceScore)
                        .put("grade", h.grade)
                        .put("reason", h.reason)
                        .put("first_line", h.firstLine)
                        .put("on_screen", h.onScreen)
                )
            }
            file.writeText(JSONObject().put("highlights", arr).toString())
        } catch (_: Throwable) {
            // Non-fatal checkpoint write failure
        }
    }
}
