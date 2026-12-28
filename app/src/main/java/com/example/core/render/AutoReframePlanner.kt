package com.example.core.render

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tuning profiles for CapCut-style Auto Reframe (smooth horizontal follow-cam
 * for 16:9 -> 9:16 single-person framing).
 *
 * Scoped specifically to IRL, Podcast, and Stage Single Comedy so each category
 * feels natural without jitter or unnecessary CPU/RAM overhead.
 */
enum class ReframeProfile(
    val id: String,
    val label: String,
    val description: String,
    val sampleIntervalSec: Double,
    val deadZone: Float,
    val emaAlpha: Float,
    val maxSpeedPerSec: Float,
    val cutJumpThreshold: Float,
    val minFaceSize: Float
) {
    IRL(
        id = "irl",
        label = "IRL",
        description = "Tracks a walking person smoothly across handheld or wide shots.",
        sampleIntervalSec = 0.65,
        deadZone = 0.045f,
        emaAlpha = 0.45f,
        maxSpeedPerSec = 0.42f,
        cutJumpThreshold = 0.34f,
        minFaceSize = 0.045f
    ),
    PODCAST(
        id = "podcast",
        label = "Podcast",
        description = "Calm single-speaker framing that ignores small head nods and breathing.",
        sampleIntervalSec = 1.0,
        deadZone = 0.085f,
        emaAlpha = 0.22f,
        maxSpeedPerSec = 0.16f,
        cutJumpThreshold = 0.28f,
        minFaceSize = 0.055f
    ),
    STAGE_COMEDY(
        id = "stage_comedy",
        label = "Stage comedy",
        description = "Follows a solo comedian pacing left-to-right across a wide stage.",
        sampleIntervalSec = 0.60,
        deadZone = 0.035f,
        emaAlpha = 0.50f,
        maxSpeedPerSec = 0.55f,
        cutJumpThreshold = 0.38f,
        minFaceSize = 0.035f
    );

    companion object {
        fun fromId(id: String?): ReframeProfile =
            entries.firstOrNull { it.id.equals(id?.trim(), ignoreCase = true) } ?: IRL

        fun fromContentKind(kind: String?): ReframeProfile = when (kind?.trim()?.lowercase()) {
            "podcast", "interview" -> PODCAST
            "comedy", "standup", "stage_comedy", "stage" -> STAGE_COMEDY
            else -> IRL
        }
    }
}

data class ReframeKeyframe(
    val timeSec: Double,
    val centerXFraction: Float
)

/**
 * Pure-JVM motion smoothing, keyframe compression, segment remapping, and FFmpeg
 * dynamic `crop` expression generator for smooth Auto Reframe panning.
 */
object AutoReframePlanner {

    const val MAX_FFMPEG_KEYFRAMES = 20
    const val MIN_MOTION_DELTA = 0.015f

    /**
     * Generates clip-relative sample timestamps (in seconds), bounded so ML Kit
     * stays lightweight and cool on phones.
     */
    fun computeSampleTimestamps(
        durationSec: Double,
        profile: ReframeProfile,
        coolRenderMode: Boolean
    ): List<Double> {
        val safeDur = durationSec.coerceAtLeast(0.5)
        val interval = if (coolRenderMode) profile.sampleIntervalSec * 1.25 else profile.sampleIntervalSec
        val maxSamples = if (coolRenderMode) 22 else 34
        val minSamples = 5
        val rawCount = (safeDur / interval).roundToInt().coerceIn(minSamples, maxSamples)
        return List(rawCount) { i ->
            ((i + 0.5) / rawCount) * safeDur
        }
    }

    /**
     * Picks the best single-person face target from detected candidate boxes `(cx, areaFraction)`.
     * Gives a slight continuity bonus to the previously tracked X position so brief background
     * passers-by (e.g., on an IRL street or comedy crowd edge) don't steal the camera.
     */
    fun selectPrimaryFaceX(
        candidates: List<Pair<Float, Float>>,
        lastCenterX: Float?
    ): Float? {
        if (candidates.isEmpty()) return null
        val best = if (lastCenterX == null) {
            candidates.maxByOrNull { it.second }
        } else {
            candidates.maxByOrNull { (cx, area) ->
                val distPenalty = abs(cx - lastCenterX) * 0.65f
                area * (1.0f - distPenalty).coerceAtLeast(0.15f)
            }
        }
        return best?.first?.coerceIn(0f, 1f)
    }

    /**
     * Turns raw `(timeSec, faceCenterXOrNull)` samples into a smooth, jitter-free
     * camera path:
     * - Holds last valid position when a face is momentarily missed (side turn, mic block).
     * - Snaps cleanly on big scene-cut jumps instead of panning across empty space.
     * - Ignores tiny micro-jitter inside `profile.deadZone`.
     * - Smooths real walking motion via EMA + max horizontal pan-speed clamp.
     * - Compresses redundant flat points and caps keyframe count for FFmpeg.
     */
    fun smoothTrack(
        rawSamples: List<Pair<Double, Float?>>,
        profile: ReframeProfile,
        fallbackCenterX: Float = 0.5f
    ): List<ReframeKeyframe> {
        if (rawSamples.isEmpty()) return emptyList()
        val sorted = rawSamples.sortedBy { it.first }
        val firstDetected = sorted.firstOrNull { it.second != null }?.second ?: fallbackCenterX
        var currentX = firstDetected.coerceIn(0f, 1f)
        var lastTime = sorted.first().first.coerceAtLeast(0.0)

        val smoothed = mutableListOf<ReframeKeyframe>()
        smoothed.add(ReframeKeyframe(timeSec = 0.0, centerXFraction = currentX))

        for ((rawTime, rawFaceX) in sorted) {
            val t = rawTime.coerceAtLeast(0.0)
            val dt = (t - lastTime).coerceAtLeast(0.05)
            lastTime = t

            val targetX = rawFaceX?.coerceIn(0f, 1f) ?: currentX // hold on miss
            val delta = targetX - currentX
            val absDelta = abs(delta)

            currentX = when {
                absDelta >= profile.cutJumpThreshold -> {
                    // Camera cut / sudden angle jump -> snap cleanly instead of panning across wall
                    targetX
                }
                absDelta < profile.deadZone -> {
                    // Ignore tiny head nods / breathing inside dead zone
                    currentX
                }
                else -> {
                    val emaStep = delta * profile.emaAlpha
                    val maxStep = (profile.maxSpeedPerSec * dt).toFloat()
                    val clampedStep = emaStep.coerceIn(-maxStep, maxStep)
                    (currentX + clampedStep).coerceIn(0f, 1f)
                }
            }

            if (smoothed.last().timeSec < t - 0.01) {
                smoothed.add(ReframeKeyframe(t, currentX))
            } else {
                smoothed[smoothed.lastIndex] = ReframeKeyframe(t, currentX)
            }
        }

        // Extend smoothly to the end timestamp if needed
        val lastSampleTime = sorted.last().first.coerceAtLeast(0.0)
        if (smoothed.last().timeSec < lastSampleTime) {
            smoothed.add(ReframeKeyframe(lastSampleTime, currentX))
        }

        return compressKeyframes(smoothed, MAX_FFMPEG_KEYFRAMES)
    }

    /**
     * Removes redundant middle points along nearly-constant segments and caps total
     * keyframes to keep the FFmpeg crop filter expression short and fast to evaluate.
     */
    internal fun compressKeyframes(
        points: List<ReframeKeyframe>,
        maxCount: Int
    ): List<ReframeKeyframe> {
        if (points.size <= 2) return points
        val reduced = mutableListOf(points.first())
        for (i in 1 until points.lastIndex) {
            val prev = reduced.last()
            val cur = points[i]
            val next = points[i + 1]
            val flatPrev = abs(cur.centerXFraction - prev.centerXFraction) < 0.008f
            val flatNext = abs(next.centerXFraction - cur.centerXFraction) < 0.008f
            if (flatPrev && flatNext) continue
            reduced.add(cur)
        }
        reduced.add(points.last())

        if (reduced.size <= maxCount) return reduced

        // Evenly thin while always keeping first and last keyframes
        val safeMax = maxCount.coerceAtLeast(2)
        return List(safeMax) { idx ->
            val mapped = (idx.toDouble() / (safeMax - 1) * (reduced.size - 1)).roundToInt()
                .coerceIn(0, reduced.lastIndex)
            reduced[mapped]
        }.distinctBy { it.timeSec }
    }

    /**
     * Remaps clip-relative reframe timestamps onto the concatenated timeline after
     * pause/filler cuts (`keptSegments`).
     */
    fun remapTrackForSegments(
        track: List<ReframeKeyframe>,
        keptSegments: List<TimeWindow>
    ): List<ReframeKeyframe> {
        if (track.size < 2 || keptSegments.isEmpty()) return track
        val remapped = mutableListOf<ReframeKeyframe>()
        var outCursor = 0.0
        for (seg in keptSegments) {
            val segDur = (seg.endSec - seg.startSec).coerceAtLeast(0.0)
            if (segDur <= 0.01) continue
            val startX = sampleTrackAt(track, seg.startSec)
            val endX = sampleTrackAt(track, seg.endSec)
            remapped.add(ReframeKeyframe(outCursor, startX))
            for (kf in track) {
                if (kf.timeSec > seg.startSec + 0.05 && kf.timeSec < seg.endSec - 0.05) {
                    remapped.add(ReframeKeyframe(outCursor + (kf.timeSec - seg.startSec), kf.centerXFraction))
                }
            }
            remapped.add(ReframeKeyframe(outCursor + segDur, endX))
            outCursor += segDur
        }
        return if (remapped.size >= 2) compressKeyframes(remapped, MAX_FFMPEG_KEYFRAMES) else track
    }

    internal fun sampleTrackAt(track: List<ReframeKeyframe>, timeSec: Double): Float {
        if (track.isEmpty()) return 0.5f
        if (timeSec <= track.first().timeSec) return track.first().centerXFraction
        if (timeSec >= track.last().timeSec) return track.last().centerXFraction
        for (i in 0 until track.lastIndex) {
            val a = track[i]
            val b = track[i + 1]
            if (timeSec in a.timeSec..b.timeSec) {
                val dt = (b.timeSec - a.timeSec).coerceAtLeast(1e-4)
                val frac = ((timeSec - a.timeSec) / dt).toFloat().coerceIn(0f, 1f)
                return (a.centerXFraction + (b.centerXFraction - a.centerXFraction) * frac).coerceIn(0f, 1f)
            }
        }
        return track.last().centerXFraction
    }

    /**
     * Builds a piecewise-linear FFmpeg expression (returning normalized X in [0..1])
     * evaluated at clip timestamp `t`.
     */
    fun buildCropXFractionExpr(
        keyframes: List<ReframeKeyframe>,
        fallbackCenterX: Float = 0.5f
    ): String {
        val safeFallback = fallbackCenterX.coerceIn(0f, 1f)
        if (keyframes.size < 2) return fmt(safeFallback.toDouble())
        val minX = keyframes.minOf { it.centerXFraction }
        val maxX = keyframes.maxOf { it.centerXFraction }
        if ((maxX - minX) < MIN_MOTION_DELTA) {
            return fmt(keyframes.map { it.centerXFraction }.average())
        }

        val capped = if (keyframes.size > MAX_FFMPEG_KEYFRAMES) {
            compressKeyframes(keyframes, MAX_FFMPEG_KEYFRAMES)
        } else keyframes

        var expr = fmt(capped.last().centerXFraction.coerceIn(0f, 1f).toDouble())
        for (i in capped.lastIndex - 1 downTo 0) {
            val a = capped[i]
            val b = capped[i + 1]
            val dt = (b.timeSec - a.timeSec).coerceAtLeast(0.05)
            val ax = a.centerXFraction.coerceIn(0f, 1f).toDouble()
            val bx = b.centerXFraction.coerceIn(0f, 1f).toDouble()
            val segExpr = if (abs(bx - ax) < 0.004) {
                fmt(ax)
            } else {
                val slope = (bx - ax) / dt
                val sign = if (slope >= 0.0) "+" else "-"
                "(${fmt(ax)}${sign}${fmt(abs(slope))}*(t-${fmt(a.timeSec)}))"
            }
            expr = "if(lt(t,${fmt(b.timeSec)}),$segExpr,$expr)"
        }
        val firstT = capped.first().timeSec
        val firstX = fmt(capped.first().centerXFraction.coerceIn(0f, 1f).toDouble())
        return if (firstT > 0.05) {
            "if(lt(t,${fmt(firstT)}),$firstX,$expr)"
        } else {
            expr
        }
    }

    /**
     * Builds the FFmpeg `crop` filter string.
     * - When `reframeTrack` has real horizontal motion, emits a single-quoted dynamic
     *   expression evaluated per frame at almost zero extra RAM/CPU cost.
     * - Otherwise emits the classic static crop filter.
     */
    fun buildCropFilter(
        outW: Int,
        outH: Int,
        cropCenterXFraction: Float,
        reframeTrack: List<ReframeKeyframe> = emptyList()
    ): String {
        val safeCx = cropCenterXFraction.coerceIn(0f, 1f)
        val hasMotion = reframeTrack.size >= 2 &&
            (reframeTrack.maxOf { it.centerXFraction } - reframeTrack.minOf { it.centerXFraction }) >= MIN_MOTION_DELTA
        return if (hasMotion) {
            val xExpr = buildCropXFractionExpr(reframeTrack, safeCx)
            "crop=$outW:$outH:'(iw-$outW)*$xExpr':(ih-$outH)/2"
        } else {
            "crop=$outW:$outH:(iw-$outW)*${fmt(safeCx.toDouble())}:(ih-$outH)/2"
        }
    }

    private fun fmt(value: Double): String = String.format(Locale.US, "%.3f", value)
}
