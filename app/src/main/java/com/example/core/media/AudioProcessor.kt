package com.example.core.media

import android.content.Context
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.ceil

data class AudioChunk(
    val index: Int,
    val file: File,
    val startSeconds: Double,
    val durationSeconds: Double
)

/**
 * Extracts mono 16 kHz FLAC audio via bundled FFmpeg and splits it into
 * ~10-minute overlapping chunks (default 600s + 4s overlap) for resumable transcription.
 */
object AudioProcessor {
    const val DEFAULT_CHUNK_SECONDS = 600.0
    const val DEFAULT_OVERLAP_SECONDS = 4.0

    fun getMediaDurationSeconds(file: File): Double {
        var retriever: MediaMetadataRetriever? = null
        return try {
            if (!file.exists() || file.length() == 0L) return 0.0
            retriever = MediaMetadataRetriever()
            retriever.setDataSource(file.absolutePath)
            val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            (ms / 1000.0).takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        } catch (_: Throwable) {
            0.0
        } finally {
            try {
                retriever?.release()
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }

    suspend fun extractAudioFlac(
        context: Context,
        videoFile: File,
        outputAudioFile: File,
        processId: String,
        onProgress: (percent: Int) -> Unit,
        onLog: (String) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        if (outputAudioFile.exists() && outputAudioFile.length() > 4096L) {
            onLog("Reusing extracted audio: ${outputAudioFile.name}")
            onProgress(100)
            return@withContext Result.success(outputAudioFile)
        }

        val duration = getMediaDurationSeconds(videoFile).takeIf { it > 0.0 }
        onLog("Extracting mono 16 kHz FLAC audio...")
        val args = listOf(
            "-y",
            "-i", videoFile.absolutePath,
            "-vn",
            "-ac", "1",
            "-ar", "16000",
            "-c:a", "flac",
            outputAudioFile.absolutePath
        )
        val result = MediaEngineManager.runFfmpeg(
            context = context,
            args = args,
            processId = processId,
            totalDurationSeconds = duration
        ) { pct, _ -> onProgress(pct) }

        if (result.cancelled) {
            return@withContext Result.failure(IllegalStateException("Audio extraction cancelled."))
        }
        if (result.exitCode != 0 || !outputAudioFile.exists() || outputAudioFile.length() == 0L) {
            return@withContext Result.failure(
                IllegalStateException(
                    "FFmpeg audio extraction failed (exit ${result.exitCode}): ${result.output.take(240)}"
                )
            )
        }
        onLog("Audio extracted (${outputAudioFile.length() / 1024} KB)")
        Result.success(outputAudioFile)
    }

    suspend fun splitIntoChunks(
        context: Context,
        audioFile: File,
        chunksDir: File,
        chunkSeconds: Double = DEFAULT_CHUNK_SECONDS,
        overlapSeconds: Double = DEFAULT_OVERLAP_SECONDS,
        processId: String,
        onLog: (String) -> Unit
    ): Result<List<AudioChunk>> = withContext(Dispatchers.IO) {
        chunksDir.mkdirs()
        val totalDuration = getMediaDurationSeconds(audioFile)
        if (totalDuration <= 0.0) {
            return@withContext Result.failure(IllegalStateException("Could not determine audio duration."))
        }

        // Single chunk shortcut if already short enough
        if (totalDuration <= chunkSeconds + 15.0 && audioFile.length() <= 23L * 1024L * 1024L) {
            return@withContext Result.success(
                listOf(AudioChunk(0, audioFile, 0.0, totalDuration))
            )
        }

        val step = (chunkSeconds - overlapSeconds).coerceAtLeast(30.0)
        val count = ceil(totalDuration / step).toInt().coerceAtLeast(1)
        val chunks = mutableListOf<AudioChunk>()

        for (i in 0 until count) {
            val start = i * step
            if (start >= totalDuration - 0.5) break
            val dur = (chunkSeconds).coerceAtMost(totalDuration - start)
            val chunkFile = File(chunksDir, String.format("chunk_%03d.flac", i))

            if (chunkFile.exists() && chunkFile.length() > 1024L) {
                chunks.add(AudioChunk(i, chunkFile, start, dur))
                continue
            }

            onLog("Creating audio chunk ${i + 1}/$count...")
            val args = listOf(
                "-y",
                "-ss", String.format("%.2f", start),
                "-t", String.format("%.2f", dur),
                "-i", audioFile.absolutePath,
                "-ac", "1",
                "-ar", "16000",
                "-c:a", "flac",
                chunkFile.absolutePath
            )
            val res = MediaEngineManager.runFfmpeg(
                context = context,
                args = args,
                processId = "${processId}_c$i"
            )
            if (res.exitCode != 0 || !chunkFile.exists() || chunkFile.length() == 0L) {
                return@withContext Result.failure(
                    IllegalStateException("Failed to split chunk $i: ${res.output.take(180)}")
                )
            }
            chunks.add(AudioChunk(i, chunkFile, start, dur))
        }
        Result.success(chunks)
    }
}
