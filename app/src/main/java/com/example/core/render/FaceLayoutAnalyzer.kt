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
    val layoutMode: String, // "center", "facetrack", "stacked", "reframe"
    val cropCenterXFraction: Float = 0.5f,
    val cropCenterYFraction: Float = 0.5f,
    val webcamBoxNorm: NormRect? = null,
    val facesDetected: Int = 0,
    val reframeTrack: List<ReframeKeyframe> = emptyList(),
    val reframeProfileUsed: String = ""
)

data class NormRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

/**
 * Samples frames from the clip span using MediaMetadataRetriever and runs the
 * bundled Google ML Kit Face Detection model (no model download required) to
 * pick facetrack center or stacked webcam panel framing.
 */
object FaceLayoutAnalyzer {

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

    internal fun resolveLayoutPlan(
        requestedMode: String,
        outputAspectRatio: String,
        isSourcePortraitOrSquare: Boolean,
        hasCustomWebcamBox: Boolean,
        centersX: List<Float>,
        centersY: List<Float>,
        cornerBoxes: List<NormRect>
    ): FaceLayoutPlan {
        if (centersX.isEmpty()) {
            return FaceLayoutPlan("center", facesDetected = 0)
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

        val allowAutoSplit = !isWideOutputAspect(outputAspectRatio) && !isSourcePortraitOrSquare
        return when {
            requestedMode == "stacked" && cornerBoxes.isNotEmpty() && (hasCustomWebcamBox || allowAutoSplit) -> {
                FaceLayoutPlan("stacked", medianX, medianY, avgBox(cornerBoxes), centersX.size)
            }
            requestedMode == "auto" && allowAutoSplit && cornerBoxes.isNotEmpty() -> {
                FaceLayoutPlan("stacked", medianX, medianY, avgBox(cornerBoxes), centersX.size)
            }
            else -> {
                // Dead zone around center so minor head jitter doesn't shift crop
                FaceLayoutPlan("facetrack", snappedX, medianY, null, centersX.size)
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
            return@withContext FaceLayoutPlan("center")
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
            val sampleCount = maxSamples.coerceIn(2, 6)
            val span = (endSeconds - startSeconds).coerceAtLeast(1.0)
            val centersX = mutableListOf<Float>()
            val centersY = mutableListOf<Float>()
            val cornerBoxes = mutableListOf<NormRect>()

            for (i in 0 until sampleCount) {
                val tSec = startSeconds + (span * (i + 0.5) / sampleCount)
                val timeUs = (tSec * 1_000_000.0).toLong()
                val rawFrame: Bitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
                    retriever.getScaledFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        480,
                        480
                    )
                } else {
                    retriever.getFrameAtTime(
                        timeUs,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC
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
                    val imgW = frame.width.toFloat().coerceAtLeast(1f)
                    val imgH = frame.height.toFloat().coerceAtLeast(1f)
                    val faces = detectFaces(detector, frame)
                    val primary = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: continue
                    val box = primary.boundingBox
                    val cx = (box.centerX() / imgW).coerceIn(0.0f, 1.0f)
                    val cy = (box.centerY() / imgH).coerceIn(0.0f, 1.0f)
                    val areaFraction = (box.width() * box.height()) / (imgW * imgH)

                    centersX.add(cx)
                    centersY.add(cy)

                    val normW = ((box.width() * 3.0f) / imgW).coerceIn(0.20f, 0.44f)
                    val normH = ((box.height() * 2.6f) / imgH).coerceIn(0.22f, 0.46f)
                    val faceCrop = NormRect(
                        left = (cx - normW / 2f).coerceIn(0f, 1f - normW),
                        top = (cy - normH / 2f).coerceIn(0f, 1f - normH),
                        width = normW,
                        height = normH
                    )

                    // Face near an edge/corner with webcam-like size suggests a streamer/PC cam overlay
                    val onEdgeOrCorner = cx < 0.38f || cx > 0.62f || cy < 0.42f || cy > 0.58f
                    if (onEdgeOrCorner && areaFraction < 0.18f) {
                        cornerBoxes.add(faceCrop)
                    }
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }

            resolveLayoutPlan(
                requestedMode = requestedMode,
                outputAspectRatio = outputAspectRatio,
                isSourcePortraitOrSquare = sourcePortraitOrSquare ?: false,
                hasCustomWebcamBox = hasCustomWebcamBox,
                centersX = centersX,
                centersY = centersY,
                cornerBoxes = cornerBoxes
            )
        } catch (_: Throwable) {
            FaceLayoutPlan("center")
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
