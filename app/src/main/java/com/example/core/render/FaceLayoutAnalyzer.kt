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
    val layoutMode: String, // "center", "facetrack", "stacked"
    val cropCenterXFraction: Float = 0.5f,
    val cropCenterYFraction: Float = 0.5f,
    val webcamBoxNorm: NormRect? = null,
    val facesDetected: Int = 0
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

    suspend fun analyzeClipLayout(
        sourceFile: File,
        startSeconds: Double,
        endSeconds: Double,
        requestedMode: String = "auto"
    ): FaceLayoutPlan = withContext(Dispatchers.IO) {
        if (requestedMode == "center") {
            return@withContext FaceLayoutPlan("center")
        }

        var retriever: MediaMetadataRetriever? = null
        var detector: com.google.mlkit.vision.face.FaceDetector? = null
        try {
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(sourceFile.absolutePath)
            detector = FaceDetection.getClient(
                FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setMinFaceSize(0.05f)
                    .build()
            )
            val sampleCount = 6
            val span = (endSeconds - startSeconds).coerceAtLeast(1.0)
            val centersX = mutableListOf<Float>()
            val centersY = mutableListOf<Float>()
            val cornerBoxes = mutableListOf<NormRect>()
            val allFaceBoxes = mutableListOf<NormRect>()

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
                    allFaceBoxes.add(faceCrop)

                    // Face near an edge/corner with webcam-like size suggests a streamer/PC cam overlay
                    val onEdgeOrCorner = cx < 0.38f || cx > 0.62f || cy < 0.42f || cy > 0.58f
                    if (onEdgeOrCorner && areaFraction < 0.18f) {
                        cornerBoxes.add(faceCrop)
                    }
                } finally {
                    if (!frame.isRecycled) frame.recycle()
                }
            }

            if (centersX.isEmpty()) {
                return@withContext FaceLayoutPlan("center", facesDetected = 0)
            }

            val medianX = centersX.sorted()[centersX.size / 2]
            val medianY = centersY.sorted()[centersY.size / 2]

            fun avgBox(boxes: List<NormRect>) = NormRect(
                left = boxes.map { it.left }.average().toFloat(),
                top = boxes.map { it.top }.average().toFloat(),
                width = boxes.map { it.width }.average().toFloat(),
                height = boxes.map { it.height }.average().toFloat()
            )

            when {
                requestedMode == "stacked" -> {
                    val chosen = when {
                        cornerBoxes.isNotEmpty() -> avgBox(cornerBoxes)
                        allFaceBoxes.isNotEmpty() -> avgBox(allFaceBoxes)
                        else -> null
                    }
                    if (chosen != null) {
                        FaceLayoutPlan("stacked", medianX, medianY, chosen, centersX.size)
                    } else {
                        FaceLayoutPlan("center", facesDetected = 0)
                    }
                }
                requestedMode == "auto" && cornerBoxes.isNotEmpty() -> {
                    FaceLayoutPlan("stacked", medianX, medianY, avgBox(cornerBoxes), centersX.size)
                }
                else -> {
                    // Dead zone around center so minor head jitter doesn't shift crop
                    val snappedX = if (kotlin.math.abs(medianX - 0.5f) < 0.12f) 0.5f else medianX
                    FaceLayoutPlan("facetrack", snappedX, medianY, null, centersX.size)
                }
            }
        } catch (_: Throwable) {
            FaceLayoutPlan("center")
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
