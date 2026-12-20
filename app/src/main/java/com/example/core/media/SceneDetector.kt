package com.example.core.media

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class SilenceRange(
    val start: Double,
    val end: Double
)

data class SceneAnalysisResult(
    val durationSeconds: Double,
    val sceneCuts: List<Double>,
    val silences: List<SilenceRange>
) {
    fun cutsInRange(start: Double, end: Double): List<Double> =
        sceneCuts.filter { it >= start && it <= end }

    fun nearestCut(target: Double, maxDelta: Double = 1.5): Double? =
        sceneCuts
            .filter { abs(it - target) <= maxDelta }
            .minByOrNull { abs(it - target) }

    fun nearestSilenceEnd(target: Double, maxDelta: Double = 1.2): Double? =
        silences
            .map { it.end }
            .filter { abs(it - target) <= maxDelta }
            .minByOrNull { abs(it - target) }

    fun nearestSilenceStart(target: Double, maxDelta: Double = 1.2): Double? =
        silences
            .map { it.start }
            .filter { abs(it - target) <= maxDelta }
            .minByOrNull { abs(it - target) }

    /**
     * Scores visual pacing / dynamic scene cuts inside [start, end] on a 35..100 scale.
     * Ideal short-form pacing has ~1 cut every 2.5–6 seconds.
     */
    fun visualActivityScore(start: Double, end: Double): Int {
        val dur = (end - start).coerceAtLeast(1.0)
        val cuts = cutsInRange(start + 0.3, end - 0.3).size
        val cutsPerTenSec = (cuts / dur) * 10.0
        val base = when {
            cutsPerTenSec >= 3.0 -> 92
            cutsPerTenSec >= 1.8 -> 84
            cutsPerTenSec >= 0.8 -> 74
            cuts >= 1 -> 65
            else -> 50
        }
        val cleanStartBonus = if (nearestCut(start, 0.8) != null) 4 else 0
        val cleanEndBonus = if (nearestCut(end, 0.8) != null) 4 else 0
        return (base + cleanStartBonus + cleanEndBonus).coerceIn(35, 100)
    }

    fun toJson(): String {
        val cutsArr = JSONArray()
        sceneCuts.filter { it.isFinite() && it >= 0.0 }.forEach { cutsArr.put(it) }
        val silArr = JSONArray()
        silences.forEach { s ->
            val st = if (s.start.isFinite() && s.start >= 0.0) s.start else 0.0
            val en = if (s.end.isFinite() && s.end >= st) s.end else st
            silArr.put(JSONObject().put("start", st).put("end", en))
        }
        return JSONObject()
            .put("duration_seconds", if (durationSeconds.isFinite() && durationSeconds >= 0.0) durationSeconds else 0.0)
            .put("scene_cuts", cutsArr)
            .put("silences", silArr)
            .toString()
    }

    companion object {
        fun fromJson(raw: String): SceneAnalysisResult? = try {
            val o = JSONObject(raw)
            val dur = o.optDouble("duration_seconds", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
            val cutsArr = o.optJSONArray("scene_cuts") ?: JSONArray()
            val cuts = buildList {
                for (i in 0 until cutsArr.length()) {
                    val v = cutsArr.optDouble(i, Double.NaN)
                    if (v.isFinite() && v >= 0.0) add(v)
                }
            }
            val silArr = o.optJSONArray("silences") ?: JSONArray()
            val silences = buildList {
                for (i in 0 until silArr.length()) {
                    val s = silArr.optJSONObject(i) ?: continue
                    val st = s.optDouble("start", 0.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
                    val en = s.optDouble("end", st).takeIf { it.isFinite() && it >= st } ?: st
                    add(SilenceRange(st, en))
                }
            }
            SceneAnalysisResult(dur, cuts, silences)
        } catch (_: Throwable) {
            null
        }
    }
}

/**
 * Fast mobile FFmpeg-based visual scene cut & silence detector.
 * Downscales video to 160px @ 4fps so even long videos analyze quickly on-device.
 */
object SceneDetector {
    private val ptsRegex = Regex("""pts_time:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val silenceStartRegex = Regex("""silence_start:\s*([0-9]+(?:\.[0-9]+)?)""")
    private val silenceEndRegex = Regex("""silence_end:\s*([0-9]+(?:\.[0-9]+)?)""")

    suspend fun analyze(
        context: Context,
        videoFile: File,
        runDir: File,
        audioFile: File? = null,
        processId: String = "scene_detect",
        sceneThreshold: Double = 0.28,
        onProgress: (String) -> Unit = {}
    ): SceneAnalysisResult = withContext(Dispatchers.IO) {
        try {
            val cacheFile = File(runDir, "scenes.json")
            if (cacheFile.exists() && cacheFile.length() in 11L..2_000_000L) {
                try {
                    SceneAnalysisResult.fromJson(cacheFile.readText())?.let { cached ->
                        return@withContext cached
                    }
                } catch (_: Throwable) {
                    // Corrupt cache — ignore and re-scan
                }
            }

            val duration = AudioProcessor.getMediaDurationSeconds(videoFile)
            if (!videoFile.exists() || !duration.isFinite() || duration <= 0.5) {
                return@withContext SceneAnalysisResult(duration.takeIf { it.isFinite() } ?: 0.0, emptyList(), emptyList())
            }

            val scanCapSec = min(duration, 1800.0)
            onProgress("Detecting visual scene cuts...")
            val sceneArgs = listOf(
                "-hide_banner",
                "-threads", "2",
                "-t", String.format(java.util.Locale.US, "%.1f", scanCapSec),
                "-i", videoFile.absolutePath,
                "-vf", "fps=2,scale=160:-2,select='gt(scene,$sceneThreshold)',showinfo",
                "-an",
                "-f", "null",
                "-"
            )
            val sceneRes = MediaEngineManager.runFfmpeg(
                context = context,
                args = sceneArgs,
                processId = "${processId}_visual",
                totalDurationSeconds = scanCapSec,
                timeoutSeconds = 45L
            ) { pct, _ ->
                if (pct % 20 == 0 || pct >= 95) {
                    onProgress("Scanning scenes ($pct%)...")
                }
            }
            val rawCuts = parseSceneCuts(sceneRes.output, minGapSeconds = 0.6)

            // Reuse extracted FLAC if available for much faster silence detection
            val audioTarget = audioFile?.takeIf { it.exists() && it.length() > 4096L } ?: videoFile
            onProgress("Scanning audio pauses & peaks...")
            val silenceArgs = listOf(
                "-hide_banner",
                "-threads", "1",
                "-t", String.format(java.util.Locale.US, "%.1f", scanCapSec),
                "-i", audioTarget.absolutePath,
                "-vn",
                "-af", "silencedetect=noise=-30dB:d=0.45",
                "-f", "null",
                "-"
            )
            val silenceRes = MediaEngineManager.runFfmpeg(
                context = context,
                args = silenceArgs,
                processId = "${processId}_silence",
                totalDurationSeconds = scanCapSec,
                timeoutSeconds = 30L
            ) { _, _ -> }
            val silences = parseSilences(silenceRes.output, duration)

            val result = SceneAnalysisResult(
                durationSeconds = duration,
                sceneCuts = rawCuts,
                silences = silences
            )
            try {
                cacheFile.writeText(result.toJson())
            } catch (_: Throwable) {
                // Non-fatal cache write error
            }
            result
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Throwable) {
            val safeDur = AudioProcessor.getMediaDurationSeconds(videoFile)
            SceneAnalysisResult(safeDur, emptyList(), emptyList())
        }
    }

    internal fun parseSceneCuts(ffmpegOutput: String, minGapSeconds: Double = 0.6): List<Double> {
        val cuts = mutableListOf<Double>()
        for (match in ptsRegex.findAll(ffmpegOutput)) {
            val t = match.groupValues[1].toDoubleOrNull() ?: continue
            if (t <= 0.1) continue
            if (cuts.isEmpty() || t - cuts.last() >= minGapSeconds) {
                cuts.add(t)
            }
        }
        return cuts
    }

    internal fun parseSilences(ffmpegOutput: String, totalDuration: Double): List<SilenceRange> {
        val ranges = mutableListOf<SilenceRange>()
        var openStart: Double? = null
        for (line in ffmpegOutput.lineSequence()) {
            silenceStartRegex.find(line)?.groupValues?.get(1)?.toDoubleOrNull()?.let { s ->
                openStart = s
            }
            silenceEndRegex.find(line)?.groupValues?.get(1)?.toDoubleOrNull()?.let { e ->
                val s = openStart ?: 0.0
                if (e > s + 0.1) {
                    ranges.add(SilenceRange(s, e))
                }
                openStart = null
            }
        }
        openStart?.let { s ->
            if (totalDuration > s + 0.1) {
                ranges.add(SilenceRange(s, totalDuration))
            }
        }
        return ranges
    }

    /**
     * Inserts concise inline `>>> SCENE CUT <<<` markers next to transcript segments
     * so the LLM ranker sees visual transitions alongside speech.
     */
    fun annotateTranscriptSegments(
        segments: List<TranscriptSegment>,
        analysis: SceneAnalysisResult?,
        maxChars: Int = 24_000
    ): String {
        val sb = StringBuilder()
        if (analysis == null || analysis.sceneCuts.isEmpty()) {
            for (s in segments) {
                if (sb.length >= maxChars) break
                val start = if (s.start.isFinite()) s.start else 0.0
                val end = if (s.end.isFinite()) s.end else start
                sb.append(String.format(java.util.Locale.US, "[%.1fs - %.1fs] %s\n", start, end, s.text.trim()))
            }
            return sb.toString().trim().take(maxChars)
        }
        var lastCutIdx = 0
        val cuts = analysis.sceneCuts
        for (s in segments) {
            if (sb.length >= maxChars) break
            val start = if (s.start.isFinite()) s.start else 0.0
            val end = if (s.end.isFinite()) s.end else start
            while (lastCutIdx < cuts.size && cuts[lastCutIdx] < start - 0.1) {
                lastCutIdx++
            }
            var cutsInside = 0
            var scan = lastCutIdx
            while (scan < cuts.size && cuts[scan] <= end + 0.1) {
                cutsInside++
                scan++
            }
            if (cutsInside > 0 && start > 0.5) {
                sb.append(String.format(java.util.Locale.US, ">>> SCENE CUT at %.1fs (%d cut(s) nearby) <<<\n", cuts[lastCutIdx], cutsInside))
            }
            sb.append(String.format(java.util.Locale.US, "[%.1fs - %.1fs] %s\n", start, end, s.text.trim()))
            lastCutIdx = scan
        }
        return sb.toString().trim().take(maxChars)
    }

    /**
     * Fallback visual-action clip windows when a video has little/no speech.
     */
    fun buildSceneFallbackWindows(
        analysis: SceneAnalysisResult,
        targetCount: Int,
        minSeconds: Double,
        maxSeconds: Double
    ): List<Pair<Double, Double>> {
        val dur = analysis.durationSeconds
        if (!dur.isFinite() || dur < 2.0) return emptyList()
        val safeMin = minSeconds.takeIf { it.isFinite() }?.coerceIn(1.0, dur) ?: min(4.0, dur)
        val safeMax = maxSeconds.takeIf { it.isFinite() }?.coerceIn(safeMin, dur) ?: max(safeMin, dur)
        val idealLow = min(4.0, dur)
        val ideal = ((safeMin + safeMax) / 2.0).coerceIn(idealLow, dur)
        val safeCount = max(1, targetCount)
        val anchorPoints = if (analysis.sceneCuts.isNotEmpty()) {
            analysis.sceneCuts.filter { it.isFinite() && it + safeMin <= dur }
        } else {
            val step = max(ideal, dur / safeCount)
            generateSequence(0.0) { it + step }.takeWhile { it + min(safeMin, dur) <= dur }.toList()
        }
        val windows = mutableListOf<Pair<Double, Double>>()
        for (start in anchorPoints) {
            if (windows.any { abs(it.first - start) < ideal * 0.65 }) continue
            val rawEnd = min(dur, start + ideal)
            val snappedEnd = analysis.nearestCut(rawEnd, maxDelta = 1.5)
                ?.takeIf { it - start in safeMin..safeMax }
                ?: rawEnd
            val lowBound = min(dur, start + safeMin)
            val highBound = max(lowBound, min(dur, start + safeMax))
            val clampedEnd = snappedEnd.coerceIn(lowBound, highBound)
            if (clampedEnd - start >= min(3.0, dur)) {
                windows.add(start to clampedEnd)
            }
            if (windows.size >= safeCount) break
        }
        return windows
    }
}
