package com.example.core.render

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.media.MediaEngineManager
import com.example.core.media.TranscriptWord
import com.example.data.model.SelfTestReport
import com.example.data.model.VideoEncoderMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import kotlin.math.roundToInt

data class RenderRequest(
    val clipId: Long,
    val rank: Int,
    val title: String,
    val sourceVideo: File,
    val outputDir: File,
    val startSeconds: Double,
    val endSeconds: Double,
    val aspectRatio: String = "9:16",
    val target720p: Boolean = false,
    val captionPreset: String = "bold", // "off", "bold", "punch", "clean", "comic"
    val captionSize: String = "m",
    val captionPlacement: Double = 0.72,
    val hookLine: String? = null,
    val persistentTitle: String? = null,
    val words: List<TranscriptWord> = emptyList(),
    val layoutMode: String = "auto",
    val encoderMode: VideoEncoderMode = VideoEncoderMode.AUTO
)

data class RenderOutcome(
    val outputFile: File,
    val layoutUsed: String,
    val captionsBurned: Boolean,
    val encoderUsed: String
)

object ClipRenderer {

    fun outputDimensions(aspectRatio: String, use720p: Boolean): Pair<Int, Int> {
        val base = if (use720p) 720 else 1080
        return when (aspectRatio) {
            "4:5" -> base to ((base * 5) / 4).let { if (it % 2 == 0) it else it + 1 }
            "1:1" -> base to base
            "16:9" -> ((base * 16) / 9).let { if (it % 2 == 0) it else it + 1 } to base
            else -> base to ((base * 16) / 9).let { if (it % 2 == 0) it else it + 1 }
        }
    }

    suspend fun renderClip(
        context: Context,
        request: RenderRequest,
        selfTest: SelfTestReport,
        onProgress: (percent: Int, message: String) -> Unit
    ): Result<RenderOutcome> = withContext(Dispatchers.IO) {
        if (!request.sourceVideo.exists()) {
            return@withContext Result.failure(IllegalStateException("Source video file not found for rendering."))
        }
        request.outputDir.mkdirs()
        val duration = (request.endSeconds - request.startSeconds).coerceAtLeast(1.0)
        val (outW, outH) = outputDimensions(request.aspectRatio, request.target720p)

        onProgress(5, "Analyzing framing with ML Kit...")
        val layoutPlan = FaceLayoutAnalyzer.analyzeClipLayout(
            sourceFile = request.sourceVideo,
            startSeconds = request.startSeconds,
            endSeconds = request.endSeconds,
            requestedMode = request.layoutMode
        )

        val wantsCaptions = request.captionPreset != "off" && request.words.isNotEmpty()
        val canBurnAss = selfTest.canUseFfmpegCaptions
        val assFile = if (wantsCaptions) {
            val placement = if (layoutPlan.layoutMode == "stacked") 0.56 else request.captionPlacement
            val assContent = AssCaptionGenerator.generateAss(
                words = request.words,
                clipStartSeconds = request.startSeconds,
                clipDurationSeconds = duration,
                width = outW,
                height = outH,
                presetId = request.captionPreset,
                sizeId = request.captionSize,
                placementFraction = placement,
                hookLine = request.hookLine,
                persistentTitle = request.persistentTitle
            )
            File(request.outputDir, "clip_${request.clipId}.ass").apply { writeText(assContent) }
        } else null

        val outFile = File(request.outputDir, "clip_${request.rank}_${request.clipId}.mp4")

        val preferredEncoder = when (request.encoderMode) {
            VideoEncoderMode.HARDWARE -> if (selfTest.hasH264MediaCodec) "h264_mediacodec" else "libx264"
            VideoEncoderMode.SOFTWARE -> if (selfTest.hasLibx264) "libx264" else "mpeg4"
            VideoEncoderMode.AUTO -> if (selfTest.hasH264MediaCodec) "h264_mediacodec" else if (selfTest.hasLibx264) "libx264" else "mpeg4"
        }

        val encodersToTry = buildList {
            add(preferredEncoder)
            if (preferredEncoder != "libx264" && selfTest.hasLibx264) add("libx264")
            if ("mpeg4" !in this) add("mpeg4")
        }

        var lastError = "Render failed."
        for (encoder in encodersToTry) {
            val burnAssThisTry = assFile != null && canBurnAss
            val args = buildFfmpegArgs(
                sourceFile = request.sourceVideo,
                outFile = outFile,
                startSeconds = request.startSeconds,
                durationSeconds = duration,
                outW = outW,
                outH = outH,
                layoutPlan = layoutPlan,
                assFile = if (burnAssThisTry) assFile else null,
                encoder = encoder
            )
            onProgress(15, "Rendering clip (${request.aspectRatio}, ${layoutPlan.layoutMode}, $encoder)...")
            val res = MediaEngineManager.runFfmpeg(
                context = context,
                args = args,
                processId = "render_${request.clipId}",
                totalDurationSeconds = duration
            ) { pct, _ ->
                onProgress(15 + (pct * 0.85).toInt(), "Rendering ($pct%)...")
            }
            if (res.exitCode == 0 && outFile.exists() && outFile.length() > 10_000L) {
                return@withContext Result.success(
                    RenderOutcome(
                        outputFile = outFile,
                        layoutUsed = layoutPlan.layoutMode,
                        captionsBurned = burnAssThisTry,
                        encoderUsed = encoder
                    )
                )
            }
            lastError = "FFmpeg ($encoder) exit ${res.exitCode}: ${res.output.take(200)}"

            // If subtitle filter failed at runtime, retry without burn-in so user still gets a playable clip
            if (burnAssThisTry) {
                val plainArgs = buildFfmpegArgs(
                    sourceFile = request.sourceVideo,
                    outFile = outFile,
                    startSeconds = request.startSeconds,
                    durationSeconds = duration,
                    outW = outW,
                    outH = outH,
                    layoutPlan = layoutPlan,
                    assFile = null,
                    encoder = encoder
                )
                val plainRes = MediaEngineManager.runFfmpeg(
                    context = context,
                    args = plainArgs,
                    processId = "render_${request.clipId}_plain",
                    totalDurationSeconds = duration
                ) { pct, _ -> onProgress(15 + (pct * 0.85).toInt(), "Rendering without captions ($pct%)...") }
                if (plainRes.exitCode == 0 && outFile.exists() && outFile.length() > 10_000L) {
                    return@withContext Result.success(
                        RenderOutcome(
                            outputFile = outFile,
                            layoutUsed = layoutPlan.layoutMode,
                            captionsBurned = false,
                            encoderUsed = encoder
                        )
                    )
                }
            }
        }
        Result.failure(IllegalStateException(lastError))
    }

    private fun buildFfmpegArgs(
        sourceFile: File,
        outFile: File,
        startSeconds: Double,
        durationSeconds: Double,
        outW: Int,
        outH: Int,
        layoutPlan: FaceLayoutPlan,
        assFile: File?,
        encoder: String
    ): List<String> {
        val vfChain = mutableListOf<String>()

        // Crop + scale based on layout plan
        if (layoutPlan.layoutMode == "stacked" && layoutPlan.webcamBoxNorm != null) {
            val topH = (outH * 0.42).roundToInt().let { if (it % 2 == 0) it else it + 1 }
            val botH = outH - topH
            val wb = layoutPlan.webcamBoxNorm
            val assEscape = assFile?.let { escapeFilterPath(it.absolutePath) }
            val subSuffix = if (assEscape != null) ",subtitles='$assEscape'" else ""
            val filterComplex =
                "[0:v]split=2[vtop][vbot];" +
                "[vtop]crop=iw*${fmt(wb.width.toDouble())}:ih*${fmt(wb.height.toDouble())}:iw*${fmt(wb.left.toDouble())}:ih*${fmt(wb.top.toDouble())}," +
                "scale=$outW:$topH:force_original_aspect_ratio=increase,crop=$outW:$topH[cam];" +
                "[vbot]scale=$outW:$botH:force_original_aspect_ratio=increase,crop=$outW:$botH[game];" +
                "[cam][game]vstack=inputs=2$subSuffix[vout]"

            return buildList {
                addAll(listOf("-y", "-ss", fmt(startSeconds), "-t", fmt(durationSeconds)))
                addAll(listOf("-i", sourceFile.absolutePath))
                addAll(listOf("-filter_complex", filterComplex, "-map", "[vout]", "-map", "0:a?"))
                addAll(listOf("-c:v", encoder))
                if (encoder == "libx264") addAll(listOf("-preset", "veryfast", "-crf", "22"))
                addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart"))
                add(outFile.absolutePath)
            }
        }

        // facetrack or center crop
        val cx = layoutPlan.cropCenterXFraction.coerceIn(0f, 1f)
        vfChain.add("scale=$outW:$outH:force_original_aspect_ratio=increase")
        vfChain.add("crop=$outW:$outH:(iw-$outW)*${fmt(cx.toDouble())}:(ih-$outH)/2")
        if (assFile != null) {
            vfChain.add("subtitles='${escapeFilterPath(assFile.absolutePath)}'")
        }

        return buildList {
            addAll(listOf("-y", "-ss", fmt(startSeconds), "-t", fmt(durationSeconds)))
            addAll(listOf("-i", sourceFile.absolutePath))
            addAll(listOf("-vf", vfChain.joinToString(",")))
            addAll(listOf("-c:v", encoder))
            if (encoder == "libx264") addAll(listOf("-preset", "veryfast", "-crf", "22"))
            addAll(listOf("-pix_fmt", "yuv420p", "-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart"))
            add(outFile.absolutePath)
        }
    }

    private fun escapeFilterPath(path: String): String =
        path.replace("\\", "/").replace(":", "\\:").replace("'", "\\'")

    private fun fmt(v: Double): String = String.format(java.util.Locale.US, "%.3f", v)

    suspend fun saveToMoviesGallery(context: Context, clipFile: File, displayTitle: String): Result<Uri> =
        withContext(Dispatchers.IO) {
            try {
                val safeName = displayTitle.replace(Regex("[^a-zA-Z0-9._ -]"), "_").take(60)
                    .ifBlank { "clipmint_clip" } + ".mp4"
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/ClipMint")
                        put(MediaStore.Video.Media.IS_PENDING, 1)
                    }
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext Result.failure(IllegalStateException("Could not create MediaStore entry."))
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(clipFile).use { input -> input.copyTo(out, 64 * 1024) }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Video.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                Result.success(uri)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    fun buildShareIntent(context: Context, clipFile: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            clipFile
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
