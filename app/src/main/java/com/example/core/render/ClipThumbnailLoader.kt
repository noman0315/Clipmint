package com.example.core.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.util.LruCache
import com.example.core.boost.ClipBoostData
import com.example.core.media.Phase2PipelineRunner
import com.example.data.local.ClipEntity
import com.example.data.model.ClipEditOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

data class ClipCardExtras(
    val hookLine: String = "",
    val boostTitle: String = "",
    val boostDescription: String = "",
    val tags: List<String> = emptyList()
)

/**
 * Loads real video thumbnails off the main thread with an in-memory LruCache
 * plus a compact JPEG disk cache, and resolves clip hook/boost metadata without blocking UI.
 */
object ClipThumbnailLoader {

    private const val MAX_DIM_PX = 420
    private val maxCacheBytes = 8 * 1024 * 1024

    private val memoryCache = object : LruCache<String, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private fun thumbCacheDir(context: Context): File =
        File(context.cacheDir, "clip_thumbs").apply { mkdirs() }

    private fun findSourceVideoForRun(context: Context, runId: Long): File? {
        val runDir = Phase2PipelineRunner.getRunDir(context, runId)
        if (!runDir.exists()) return null
        return runDir.listFiles()?.firstOrNull { f ->
            f.isFile && f.name.startsWith("source.") &&
                f.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
        }
    }

    private fun cacheKeyFor(clip: ClipEntity, isRendered: Boolean, sourceFile: File): String {
        val stamp = if (isRendered) sourceFile.lastModified() else sourceFile.lastModified()
        val timeBucket = if (isRendered) 1200L else (clip.startSeconds * 1000.0).toLong()
        return "c_${clip.id}_${if (isRendered) "r" else "s"}_${timeBucket}_$stamp"
    }

    suspend fun loadThumbnail(context: Context, clip: ClipEntity): Bitmap? = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val renderedFile = clip.filePath.takeIf { it.isNotBlank() }?.let { File(it) }
        val isRendered = renderedFile != null && renderedFile.exists() && renderedFile.length() > 0L
        val targetFile = if (isRendered) renderedFile!! else findSourceVideoForRun(appCtx, clip.runId) ?: return@withContext null

        val key = cacheKeyFor(clip, isRendered, targetFile)
        memoryCache.get(key)?.let { if (!it.isRecycled) return@withContext it }

        val diskFile = File(thumbCacheDir(appCtx), "$key.jpg")
        if (diskFile.exists() && diskFile.length() > 0L) {
            val fromDisk = runCatching { BitmapFactory.decodeFile(diskFile.absolutePath) }.getOrNull()
            if (fromDisk != null) {
                memoryCache.put(key, fromDisk)
                return@withContext fromDisk
            }
        }

        val retriever = MediaMetadataRetriever()
        val extracted = try {
            retriever.setDataSource(targetFile.absolutePath)
            val timeUs = if (isRendered) {
                val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val pickMs = when {
                    durMs > 2400L -> 1200L
                    durMs > 400L -> durMs / 3L
                    else -> 0L
                }
                pickMs * 1000L
            } else {
                val seekSec = (clip.startSeconds + 1.0)
                    .coerceAtMost(clip.endSeconds.coerceAtLeast(clip.startSeconds + 0.5))
                (seekSec.coerceAtLeast(0.0) * 1_000_000.0).toLong()
            }

            val raw = retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            raw?.let { scaleDown(it, MAX_DIM_PX) }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }

        if (extracted != null) {
            memoryCache.put(key, extracted)
            runCatching {
                FileOutputStream(diskFile).use { out ->
                    extracted.compress(Bitmap.CompressFormat.JPEG, 82, out)
                }
            }
            pruneDiskCache(thumbCacheDir(appCtx))
        }
        extracted
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        val longest = maxOf(w, h)
        if (longest <= maxDim || w <= 0 || h <= 0) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(src, newW, newH, true)
        if (scaled !== src) src.recycle()
        return scaled
    }

    private fun pruneDiskCache(dir: File) {
        runCatching {
            val files = dir.listFiles()?.filter { it.isFile } ?: return
            if (files.size > 140) {
                files.sortedByDescending { it.lastModified() }
                    .drop(100)
                    .forEach { it.delete() }
            }
        }
    }

    fun evictForClip(context: Context, clipId: Long) {
        val prefix = "c_${clipId}_"
        memoryCache.snapshot().keys
            .filter { it.startsWith(prefix) }
            .forEach { memoryCache.remove(it) }
        runCatching {
            thumbCacheDir(context).listFiles()
                ?.filter { it.name.startsWith(prefix) }
                ?.forEach { it.delete() }
        }
    }

    suspend fun loadExtras(context: Context, clip: ClipEntity): ClipCardExtras = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val runDir = Phase2PipelineRunner.getRunDir(appCtx, clip.runId)
        val clipsDir = File(runDir, "clips")

        val editHook = runCatching {
            ClipEditOptions.loadForClip(clipsDir, clip.id).hookLine.trim()
        }.getOrDefault("")

        val highlightHook = if (editHook.isNotBlank()) "" else runCatching {
            val f = File(runDir, "highlights.json")
            if (!f.exists()) return@runCatching ""
            val arr = JSONObject(f.readText()).optJSONArray("highlights") ?: return@runCatching ""
            var bestMatch = ""
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val startDiff = abs(obj.optDouble("start_seconds", -999.0) - clip.startSeconds)
                val sameRank = obj.optInt("rank", -1) == clip.rank
                if (sameRank || startDiff < 1.5) {
                    val line = obj.optString("first_line", "").trim()
                    if (line.isNotBlank()) {
                        bestMatch = line
                        if (sameRank) break
                    }
                }
            }
            bestMatch
        }.getOrDefault("")

        val boost = runCatching { ClipBoostData.loadForClip(clipsDir, clip.id) }.getOrNull()
        val yt = boost?.youtubeShorts
        val ig = boost?.instagramReels
        val tt = boost?.tiktok

        val boostTitle = sequenceOf(yt?.title, ig?.title, tt?.title)
            .firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
        val boostDesc = sequenceOf(yt?.description, ig?.description, tt?.description)
            .firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
        val boostTags = sequenceOf(yt?.hashtags, ig?.hashtags, tt?.hashtags)
            .firstOrNull { !it.isNullOrEmpty() }.orEmpty()

        val resolvedTags = boostTags.ifEmpty {
            BatchZipExporter.buildSmartHashtags(clip.title, clip.reason, clip.layout)
        }

        val resolvedHook = when {
            editHook.isNotBlank() -> editHook
            highlightHook.isNotBlank() -> highlightHook
            else -> clip.reason.trim().substringBefore(". ").take(90)
        }

        ClipCardExtras(
            hookLine = resolvedHook,
            boostTitle = boostTitle,
            boostDescription = boostDesc,
            tags = resolvedTags
        )
    }
}
