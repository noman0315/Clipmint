package com.example.core.render

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

data class FaceLayoutPlan(
    val layoutMode: String, // "center", "facetrack", "stacked", "reframe", "grid"
    val cropCenterXFraction: Float = 0.5f,
    val cropCenterYFraction: Float = 0.5f,
    val webcamBoxNorm: NormRect? = null,
    val facesDetected: Int = 0,
    val reframeTrack: List<ReframeKeyframe> = emptyList(),
    val reframeProfileUsed: String = "",
    val detectedReason: String = ""
)

data class NormRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

/**
 * Samples 5-6 frames (start, middle, end) from the clip span using MediaMetadataRetriever
 * and runs bundled Google ML Kit Face Detection plus a lightweight tile-grid check to pick
 * one locked layout for the entire clip:
 *   - "stacked": Gameplay + Facecam (1 small fixed face in a corner/edge)
 *   - "grid": Grid / Video Call (>= 4 faces or visual tile separators)
 *   - "reframe" / "facetrack": Single Speaker (gentle smooth tracking)
 *   - "center": Gameplay Only (no faces)
 */
object FaceLayoutAnalyzer {

    fun displayLabelForMode(mode: String?): String = when (mode?.trim()?.lowercase()) {
        "stacked" -> "Gameplay + Facecam"
        "grid" -> "Grid / Call"
        "reframe", "facetrack" -> "Single Speaker"
        "center" -> "Gameplay Only"
        "auto", null, "" -> "Auto"
        else -> mode.replaceFirstChar { it.uppercase() }
    }

    internal fun isPortraitOrSquareSource(width: Int, height: Int, rotationDegrees: Int = 0): Boolean {
        if (width <= 0 || height <= 0) return false
        val rot = ((rotationDegrees % 360) + 360) % 360
        val displayW = if (rot == 90 || rot == 270) height else width
        val displayH = if (rot == 90 || rot == 270) width else height
        return displayW <= displayH * 1.05f
    }

    internal fun isWideOutputAspect(aspectRatio: String): Boolean {
        val parts = aspectRatio.trim().lowercase().split(':', 'x')
        if (parts.size == 2) {
            val w = parts[0].trim().toFloatOrNull()
            val h = parts[1].trim().toFloatOrNull()
            if (w != null && h != null && h > 0f) {
                return w > h * 1.05f
            }
        }
        return false
    }

    /**
     * Detects straight interior horizontal + vertical separator lines (typical of Zoom/Meet/Discord
     * video-call grids) on a small grayscale luminance buffer.
     * Pure JVM function so it can be unit-tested directly without Android Bitmaps.
     */
    internal fun detectTileGridFromLuminance(luma: FloatArray, width: Int, height: Int): Boolean {
        if (width < 24 || height < 18 || luma.size < width * height) return false

        var sum = 0.0
        var sumSq = 0.0
        val total = width * height
        for (i in 0 until total) {
            val v = luma[i].toDouble()
            sum += v
            sumSq += v * v
        }
        val mean = sum / total
        val variance = (sumSq / total) - (mean * mean)
        // Reject blank/solid-black/solid-color frames
        if (variance < 0.008) return false

        fun isHorizontalBorder(y: Int): Boolean {
            if (y < 2 || y >= height - 2) return false
            val rowOff = y * width
            val aboveOff = (y - 2) * width
            val belowOff = (y + 2) * width
            var rowSum = 0.0
            var rowSumSq = 0.0
            var diffSum = 0.0
            for (x in 0 until width) {
                val c = luma[rowOff + x].toDouble()
                val a = luma[aboveOff + x].toDouble()
                val b = luma[belowOff + x].toDouble()
                rowSum += c
                rowSumSq += c * c
                diffSum += kotlin.math.abs(c - a) + kotlin.math.abs(c - b)
            }
            val rowMean = rowSum / width
            val rowVar = (rowSumSq / width) - (rowMean * rowMean)
            val avgDiff = diffSum / (width * 2.0)
            // Uniform straight border (low variance along the line) with clear jump to neighbor rows
            val isDarkOrUniform = rowMean < 0.24 || rowVar < 0.0045
            val distinctPixels = run {
                var hits = 0
                for (x in 0 until width) {
                    val c = luma[rowOff + x]
                    val neighborAvg = 0.5f * (luma[aboveOff + x] + luma[belowOff + x])
                    if (kotlin.math.abs(c - neighborAvg) > 0.06f && kotlin.math.abs(c - rowMean.toFloat()) < 0.14f) {
                        hits++
                    }
                }
                hits >= (width * 0.70f)
            }
            return isDarkOrUniform && avgDiff > 0.08 && distinctPixels
        }

        fun isVerticalBorder(x: Int): Boolean {
            if (x < 2 || x >= width - 2) return false
            var colSum = 0.0
            var colSumSq = 0.0
            var diffSum = 0.0
            for (y in 0 until height) {
                val c = luma[y * width + x].toDouble()
                val l = luma[y * width + (x - 2)].toDouble()
                val r = luma[y * width + (x + 2)].toDouble()
                colSum += c
                colSumSq += c * c
                diffSum += kotlin.math.abs(c - l) + kotlin.math.abs(c - r)
            }
            val colMean = colSum / height
            val colVar = (colSumSq / height) - (colMean * colMean)
            val avgDiff = diffSum / (height * 2.0)
            val isDarkOrUniform = colMean < 0.24 || colVar < 0.0045
            val distinctPixels = run {
                var hits = 0
                for (y in 0 until height) {
                    val c = luma[y * width + x]
                    val neighborAvg = 0.5f * (luma[y * width + (x - 2)] + luma[y * width + (x + 2)])
                    if (kotlin.math.abs(c - neighborAvg) > 0.06f && kotlin.math.abs(c - colMean.toFloat()) < 0.14f) {
                        hits++
                    }
                }
                hits >= (height * 0.70f)
            }
            return isDarkOrUniform && avgDiff > 0.08 && distinctPixels
        }

        fun countClusters(indices: List<Int>, minGap: Int): Int {
            if (indices.isEmpty()) return 0
            var count = 1
            var last = indices[0]
            for (i in 1 until indices.size) {
                if (indices[i] - last >= minGap) {
                    count++
                    last = indices[i]
                }
            }
            return count
        }

        val hStart = (height * 0.18f).toInt().coerceAtLeast(2)
        val hEnd = (height * 0.82f).toInt().coerceAtMost(height - 3)
        val vStart = (width * 0.16f).toInt().coerceAtLeast(2)
        val vEnd = (width * 0.84f).toInt().coerceAtMost(width - 3)

        val hLines = (hStart..hEnd).filter { isHorizontalBorder(it) }
        val vLines = (vStart..vEnd).filter { isVerticalBorder(it) }

        val hBands = countClusters(hLines, (height * 0.14f).toInt().coerceAtLeast(4))
        val vBands = countClusters(vLines, (width * 0.14f).toInt().coerceAtLeast(4))

        // At least 1 interior horizontal AND 1 interior vertical separator => >= 2x2 (4+) tiles
        return hBands >= 1 && vBands >= 1 && (hBands + vBands) >= 2
    }

    private fun isGridFrame(bitmap: Bitmap): Boolean {
        val tw = 96
        val th = 54
        val tiny = if (bitmap.width == tw && bitmap.height == th) {
            bitmap
        } else {
            Bitmap.createScaledBitmap(bitmap, tw, th, true)
        }
        return try {
            val pixels = IntArray(tw * th)
            tiny.getPixels(pixels, 0, tw, 0, 0, tw, th)
            val luma = FloatArray(tw * th) { i ->
                val p = pixels[i]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                (0.299f * r + 0.587f * g + 0.114f * b) / 255f
            }
            detectTileGridFromLuminance(luma, tw, th)
        } catch (_: Throwable) {
            false
        } finally {
            if (tiny !== bitmap && !tiny.isRecycled) tiny.recycle()
        }
    }

    internal fun resolveLayoutPlan(
        requestedMode: String,
        outputAspectRatio: String,
        isSourcePortraitOrSquare: Boolean,
        hasCustomWebcamBox: Boolean,
        centersX: List<Float>,
        centersY: List<Float>,
        cornerBoxes: List<NormRect>,
        facesPerFrame: List<Int> = emptyList(),
        gridFramesDetected: Int = 0,
        primaryAreas: List<Float> = emptyList()
    ): FaceLayoutPlan {
        val maxFaces = facesPerFrame.maxOrNull() ?: if (centersX.isEmpty()) 0 else 1
        val avgFaces = if (facesPerFrame.isNotEmpty()) facesPerFrame.average() else 0.0
        val framesWithFourPlus = facesPerFrame.count { it >= 4 }

        if (requestedMode == "grid") {
            return FaceLayoutPlan(
                layoutMode = "grid",
                facesDetected = maxFaces,
                detectedReason = "Manual: Grid / Call"
            )
        }
        if (requestedMode == "center") {
            return FaceLayoutPlan(
                layoutMode = "center",
                facesDetected = 0,
                detectedReason = "Manual: Gameplay Only"
            )
        }

        // In Auto mode, detect Zoom/Meet/Discord call grids FIRST before considering facecam or tracking.
        val isAutoGrid = requestedMode == "auto" &&
            !isWideOutputAspect(outputAspectRatio) &&
            (framesWithFourPlus >= 2 || (maxFaces >= 4 && avgFaces >= 2.5) || gridFramesDetected >= 2)
        if (isAutoGrid) {
            val reason = when {
                framesWithFourPlus >= 2 || (maxFaces >= 4 && avgFaces >= 2.5) ->
                    "Detected video call grid ($maxFaces faces)"
                else -> "Detected multi-tile grid layout"
            }
            return FaceLayoutPlan(
                layoutMode = "grid",
                cropCenterXFraction = 0.5f,
                cropCenterYFraction = 0.5f,
                webcamBoxNorm = null,
                facesDetected = maxFaces,
                reframeTrack = emptyList(),
                detectedReason = reason
            )
        }

        if (centersX.isEmpty()) {
            return FaceLayoutPlan(
                layoutMode = "center",
                facesDetected = 0,
                detectedReason = "No face found (Gameplay Only)"
            )
        }

        val medianX = centersX.sorted()[centersX.size / 2]
        val medianY = centersY.sorted()[centersY.size / 2]
        val snappedX = if (kotlin.math.abs(medianX - 0.5f) < 0.12f) 0.5f else medianX

        fun avgBox(boxes: List<NormRect>) = NormRect(
            left = boxes.map { it.left }.average().toFloat(),
            top = boxes.map { it.top }.average().toFloat(),
            width = boxes.map { it.width }.average().toFloat(),
            height = boxes.map { it.height }.average().toFloat()
        )

        val cornerStable = if (cornerBoxes.size >= 2) {
            val cxs = cornerBoxes.map { it.left + it.width / 2f }
            val cys = cornerBoxes.map { it.top + it.height / 2f }
            val spreadX = (cxs.maxOrNull() ?: 0f) - (cxs.minOrNull() ?: 0f)
            val spreadY = (cys.maxOrNull() ?: 0f) - (cys.minOrNull() ?: 0f)
            spreadX <= 0.18f && spreadY <= 0.18f
        } else {
            cornerBoxes.isNotEmpty()
        }

        val allowAutoSplit = !isWideOutputAspect(outputAspectRatio) && !isSourcePortraitOrSquare
        return when {
            requestedMode == "stacked" && cornerBoxes.isNotEmpty() && (hasCustomWebcamBox || allowAutoSplit) -> {
                FaceLayoutPlan(
                    layoutMode = "stacked",
                    cropCenterXFraction = medianX,
                    cropCenterYFraction = medianY,
                    webcamBoxNorm = avgBox(cornerBoxes),
                    facesDetected = maxFaces,
                    detectedReason = "Locked Gameplay + Facecam"
                )
            }
            requestedMode == "auto" && allowAutoSplit && cornerBoxes.isNotEmpty() && cornerStable -> {
                FaceLayoutPlan(
                    layoutMode = "stacked",
                    cropCenterXFraction = medianX,
                    cropCenterYFraction = medianY,
                    webcamBoxNorm = avgBox(cornerBoxes),
                    facesDetected = maxFaces,
                    detectedReason = "Detected fixed facecam + gameplay"
                )
            }
            else -> {
                // Dead zone around center so minor head jitter doesn't shift crop
                val avgArea = if (primaryAreas.isNotEmpty()) primaryAreas.average() else 0.0
                val reason = if (avgArea >= 0.08) {
                    "Detected single speaker"
                } else {
                    "Single speaker framing"
                }
                FaceLayoutPlan(
                    layoutMode = "facetrack",
                    cropCenterXFraction = snappedX,
                    cropCenterYFraction = medianY,
                    webcamBoxNorm = null,
                    facesDetected = maxFaces,
                    detectedReason = reason
                )
            }
        }
    }

    suspend fun analyzeClipLayout(
        sourceFile: File,
        startSeconds: Double,
        endSeconds: Double,
        requestedMode: String = "auto",
        outputAspectRatio: String = "9:16",
        hasCustomWebcamBox: Boolean = false,
        maxSamples: Int = 6
    ): FaceLayoutPlan = withContext(Dispatchers.IO) {
        if (requestedMode == "center") {
            return@withContext FaceLayoutPlan(
                layoutMode = "center",
                detectedReason = "Manual: Gameplay Only"
            )
        }
        if (requestedMode == "grid") {
            return@withContext FaceLayoutPlan(
                layoutMode = "grid",
                detectedReason = "Manual: Grid / Call"
            )
        }

        var retriever: MediaMetadataRetriever? = null
        var detector: com.google.mlkit.vision.face.FaceDetector? = null
        try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(sourceFile.absolutePath)

            val metaWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val metaHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val metaRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            var sourcePortraitOrSquare = if (metaWidth > 0 && metaHeight > 0) {
                isPortraitOrSquareSource(metaWidth, metaHeight, metaRotation)
            } else null

            detector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setMinFaceSize(0.05f)
                    .build()
            )
            // Always sample 5-6 exact frames across start, middle, and end (quality over speed).
            val sampleCount = maxSamples.coerceIn(5, 6)
            val span = (endSeconds - startSeconds).coerceAtLeast(1.0)
            val centersX = mutableListOf<Float>()
            val centersY = mutableListOf<Float>()
            val cornerBoxes = mutableListOf<NormRect>()
            val facesPerFrame = mutableListOf<Int>()
            val primaryAreas = mutableListOf<Float>()
            val rawTimedSamples = mutableListOf<Pair<Double, Float?>>()
            var gridFramesDetected = 0

            for (i in 0 until sampleCount) {
                // Span from near-start through middle to near-end
                val frac = if (sampleCount <= 1) 0.5 else 0.08 + (0.84 * i / (sampleCount - 1))
                val relSec = span * frac
                val tSec = startSeconds + relSec
                val timeUs = (tSec * 1_000_000.0).toLong()
                val rawFrame: Bitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        480,
                        480
                    )
                } else {
                    retriever.getFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST
                    )
                } ?: continue

                val frame = if (rawFrame.width > 480 || rawFrame.height > 480) {
                    val scale = 480f / maxOf(rawFrame.width, rawFrame.height)
                    val sw = (rawFrame.width * scale).toInt().coerceAtLeast(16)
                    val sh = (rawFrame.height * scale).toInt().coerceAtLeast(16)
                    val scaled = Bitmap.createScaledBitmap(rawFrame, sw, sh, false)
                    if (scaled != rawFrame) rawFrame.recycle()
                    scaled
                } else rawFrame

                try {
                    if (sourcePortraitOrSquare == null) {
                        sourcePortraitOrSquare = isPortraitOrSquareSource(frame.width, frame.height, 0)
                    }
                    if (isGridFrame(frame)) {
                        gridFramesDetected++
                    }
                    val imgW = frame.width.toFloat().coerceAtLeast(1f)
                    val imgH = frame.height.toFloat().coerceAtLeast(1f)
                    val faces = detectFaces(detector, frame).filter {
                        it.boundingBox.width() >= 10 && it.boundingBox.height() >= 10
                    }
                    facesPerFrame.add(faces.size)
                    val primary = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() }
                    if (primary == null) {
                        rawTimedSamples.add(relSec to null)
                        continue
                    }
                    val box = primary.boundingBox
                    val cx = (box.centerX() / imgW).coerceIn(0.0f, 1.0f)
                    val cy = (box.centerY() / imgH).coerceIn(0.0f, 1.0f)
                    val areaFraction = (box.width() * box.height()) / (imgW * imgH)

                    centersX.add(cx)
                    centersY.add(cy)
                    primaryAreas.add(areaFraction)
                    rawTimedSamples.add(relSec to cx)

                    val normW = ((box.width() * 3.0f) / imgW).coerceIn(0.20f, 0.44f)
                    val normH = ((box.height() * 2.6f) / imgH).coerceIn(0.22f, 0.46f)
                    val faceCrop = NormRect(
                        left = (cx - normW / 2f).coerceIn(0f, 1f - normW),
                        top = (cy - normH / 2f).coerceIn(0f, 1f - normH),
                        width = normW,
                        height = normH
                    )

                    // Only count as a webcam overlay when there is 1 face sitting stably in a corner/edge.
                    // Multi-face Zoom/call grids must never populate cornerBoxes.
                    val onEdgeOrCorner = cx < 0.38f || cx > 0.62f || cy < 0.42f || cy > 0.58f
                    if (faces.size == 1 && onEdgeOrCorner && areaFraction < 0.18f) {
                        cornerBoxes.add(faceCrop)
                    }
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }

            val resolved = resolveLayoutPlan(
                requestedMode = requestedMode,
                outputAspectRatio = outputAspectRatio,
                isSourcePortraitOrSquare = sourcePortraitOrSquare ?: false,
                hasCustomWebcamBox = hasCustomWebcamBox,
                centersX = centersX,
                centersY = centersY,
                cornerBoxes = cornerBoxes,
                facesPerFrame = facesPerFrame,
                gridFramesDetected = gridFramesDetected,
                primaryAreas = primaryAreas
            )

            // If Auto picked a single speaker on a wide source and the speaker moves across the frame,
            // build a gentle smooth tracking path directly from these 6 samples (no extra scan, zero jumps).
            val isSingleSpeakerMoving = resolved.layoutMode == "facetrack" &&
                requestedMode == "auto" &&
                !(sourcePortraitOrSquare ?: false) &&
                !isWideOutputAspect(outputAspectRatio) &&
                centersX.size >= 3 &&
                ((centersX.maxOrNull() ?: 0f) - (centersX.minOrNull() ?: 0f)) >= 0.08f

            if (isSingleSpeakerMoving) {
                val track = AutoReframePlanner.smoothTrack(
                    rawSamples = rawTimedSamples,
                    profile = ReframeProfile.PODCAST,
                    fallbackCenterX = resolved.cropCenterXFraction
                )
                if (track.size >= 2) {
                    resolved.copy(
                        layoutMode = "reframe",
                        reframeTrack = track,
                        reframeProfileUsed = ReframeProfile.PODCAST.id,
                        detectedReason = "Single speaker (smooth follow)"
                    )
                } else resolved
            } else resolved
        } catch (_: Throwable) {
            FaceLayoutPlan("center", detectedReason = "Fallback: Gameplay Only")
        } finally {
            try { detector?.close() } catch (_: Throwable) {}
            try { retriever?.release() } catch (_: Throwable) {}
        }
    }

    /**
     * Tracks a single person across a wide source video (e.g., 16:9 -> 9:16) and builds a
     * smooth, jitter-free horizontal pan path tailored for IRL, Podcast, or Stage Comedy.
     * Uses the already-bundled ML Kit Face Detection model (0 extra APK size).
     */
    suspend fun analyzeReframeTrack(
        sourceFile: File,
        startSeconds: Double,
        endSeconds: Double,
        profile: ReframeProfile,
        outputAspectRatio: String = "9:16",
        coolRenderMode: Boolean = true
    ): FaceLayoutPlan = withContext(Dispatchers.IO) {
        if (isWideOutputAspect(outputAspectRatio)) {
            return@withContext FaceLayoutPlan(
                layoutMode = "center",
                reframeProfileUsed = profile.id
            )
        }
        var retriever: MediaMetadataRetriever? = null
        var detector: com.google.mlkit.vision.face.FaceDetector? = null
        try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(sourceFile.absolutePath)

            val metaWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val metaHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val metaRotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (metaWidth > 0 && metaHeight > 0 && isPortraitOrSquareSource(metaWidth, metaHeight, metaRotation)) {
                return@withContext FaceLayoutPlan(
                    layoutMode = "center",
                    reframeProfileUsed = profile.id
                )
            }

            val span = (endSeconds - startSeconds).coerceAtLeast(1.0)
            val sampleTimes = AutoReframePlanner.computeSampleTimestamps(
                durationSec = span,
                profile = profile,
                coolRenderMode = coolRenderMode
            )

            detector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setMinFaceSize(profile.minFaceSize)
                    .build()
            )

            val rawSamples = mutableListOf<Pair<Double, Float?>>()
            val detectedXs = mutableListOf<Float>()
            val detectedYs = mutableListOf<Float>()
            var lastTrackedX: Float? = null

            for (relSec in sampleTimes) {
                val timeUs = ((startSeconds + relSec) * 1_000_000.0).toLong()
                val rawFrame: Bitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST,
                        384,
                        384
                    )
                } else {
                    retriever.getFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST
                    )
                } ?: run {
                    rawSamples.add(relSec to null)
                    continue
                }

                val frame = if (rawFrame.width > 384 || rawFrame.height > 384) {
                    val scale = 384f / maxOf(rawFrame.width, rawFrame.height)
                    val sw = (rawFrame.width * scale).toInt().coerceAtLeast(16)
                    val sh = (rawFrame.height * scale).toInt().coerceAtLeast(16)
                    val scaled = Bitmap.createScaledBitmap(rawFrame, sw, sh, false)
                    if (scaled != rawFrame) rawFrame.recycle()
                    scaled
                } else rawFrame

                try {
                    val imgW = frame.width.toFloat().coerceAtLeast(1f)
                    val imgH = frame.height.toFloat().coerceAtLeast(1f)
                    val faces = detectFaces(detector, frame)
                    val candidates = faces.map { f ->
                        val box = f.boundingBox
                        val cx = (box.centerX() / imgW).coerceIn(0f, 1f)
                        val area = ((box.width() * box.height()) / (imgW * imgH)).coerceAtLeast(0.0001f)
                        cx to area
                    }
                    val chosenX = AutoReframePlanner.selectPrimaryFaceX(candidates, lastTrackedX)
                    if (chosenX != null) {
                        lastTrackedX = chosenX
                        detectedXs.add(chosenX)
                        val primaryFace = faces.maxByOrNull { f -> f.boundingBox.width() * f.boundingBox.height() }
                        if (primaryFace != null) {
                            detectedYs.add((primaryFace.boundingBox.centerY() / imgH).coerceIn(0f, 1f))
                        }
                    }
                    rawSamples.add(relSec to chosenX)
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }

            if (detectedXs.isEmpty()) {
                return@withContext FaceLayoutPlan(
                    layoutMode = "center",
                    cropCenterXFraction = 0.5f,
                    facesDetected = 0,
                    reframeProfileUsed = profile.id
                )
            }

            val medianX = detectedXs.sorted()[detectedXs.size / 2]
            val medianY = if (detectedYs.isNotEmpty()) detectedYs.sorted()[detectedYs.size / 2] else 0.5f
            val track = AutoReframePlanner.smoothTrack(
                rawSamples = rawSamples,
                profile = profile,
                fallbackCenterX = medianX
            )

            FaceLayoutPlan(
                layoutMode = "reframe",
                cropCenterXFraction = medianX,
                cropCenterYFraction = medianY,
                facesDetected = detectedXs.size,
                reframeTrack = track,
                reframeProfileUsed = profile.id
            )
        } catch (_: Throwable) {
            FaceLayoutPlan(
                layoutMode = "center",
                reframeProfileUsed = profile.id
            )
        } finally {
            try { detector?.close() } catch (_: Throwable) {}
            try { retriever?.release() } catch (_: Throwable) {}
        }
    }

    private suspend fun detectFaces(
        detector: com.google.mlkit.vision.face.FaceDetector,
        bitmap: Bitmap
    ) = suspendCancellableCoroutine { cont ->
        val image = InputImage.fromBitmap(bitmap, 0)
        detector.process(image)
            .addOnSuccessListener { faces ->
                if (cont.isActive) cont.resume(faces)
            }
            .addOnFailureListener {
                if (cont.isActive) cont.resume(emptyList())
            }
    }
}
