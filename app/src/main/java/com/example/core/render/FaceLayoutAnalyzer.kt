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

        val retriever = MediaMetadataRetriever()
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.08f)
                .build()
        )
        try {
            retriever.setDataSource(sourceFile.absolutePath)
            val sampleCount = 5
            val span = (endSeconds - startSeconds).coerceAtLeast(1.0)
            val centersX = mutableListOf<Float>()
            val centersY = mutableListOf<Float>()
            val cornerBoxes = mutableListOf<NormRect>()

            for (i in 0 until sampleCount) {
                val tSec = startSeconds + (span * (i + 0.5) / sampleCount)
                val frame: Bitmap = retriever.getFrameAtTime(
                    (tSec * 1_000_000.0).toLong(),
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                ) ?: continue

                val imgW = frame.width.toFloat().coerceAtLeast(1f)
                val imgH = frame.height.toFloat().coerceAtLeast(1f)
                val faces = detectFaces(detector, frame)
                frame.recycle()

                val primary = faces.maxByOrNull { it.boundingBox.width() * it.boundingBox.height() } ?: continue
                val box = primary.boundingBox
                val cx = (box.centerX() / imgW).coerceIn(0.0f, 1.0f)
                val cy = (box.centerY() / imgH).coerceIn(0.0f, 1.0f)
                val areaFraction = (box.width() * box.height()) / (imgW * imgH)

                centersX.add(cx)
                centersY.add(cy)

                // Small face in a corner suggests a streamer webcam overlay
                val inCorner = (cx < 0.30f || cx > 0.70f) && (cy < 0.35f || cy > 0.65f)
                if (inCorner && areaFraction < 0.08f) {
                    val normW = ((box.width() * 2.8f) / imgW).coerceIn(0.18f, 0.38f)
                    val normH = ((box.height() * 2.4f) / imgH).coerceIn(0.20f, 0.42f)
                    cornerBoxes.add(
                        NormRect(
                            left = (cx - normW / 2f).coerceIn(0f, 1f - normW),
                            top = (cy - normH / 2f).coerceIn(0f, 1f - normH),
                            width = normW,
                            height = normH
                        )
                    )
                }
            }

            if (centersX.isEmpty()) {
                return@withContext FaceLayoutPlan("center", facesDetected = 0)
            }

            val medianX = centersX.sorted()[centersX.size / 2]
            val medianY = centersY.sorted()[centersY.size / 2]

            if ((requestedMode == "stacked" || requestedMode == "auto") && cornerBoxes.size >= 2) {
                val avgBox = NormRect(
                    left = cornerBoxes.map { it.left }.average().toFloat(),
                    top = cornerBoxes.map { it.top }.average().toFloat(),
                    width = cornerBoxes.map { it.width }.average().toFloat(),
                    height = cornerBoxes.map { it.height }.average().toFloat()
                )
                FaceLayoutPlan("stacked", medianX, medianY, avgBox, centersX.size)
            } else {
                // Dead zone around center so minor head jitter doesn't shift crop
                val snappedX = if (kotlin.math.abs(medianX - 0.5f) < 0.12f) 0.5f else medianX
                FaceLayoutPlan("facetrack", snappedX, medianY, null, centersX.size)
            }
        } catch (_: Exception) {
            FaceLayoutPlan("center")
        } finally {
            try { detector.close() } catch (_: Exception) {}
            try { retriever.release() } catch (_: Exception) {}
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
