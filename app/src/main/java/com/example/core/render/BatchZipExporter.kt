package com.example.core.render

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.boost.ClipBoostData
import com.example.data.local.ClipEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class BatchZipResult(
    val shareableZipFile: File,
    val fileName: String,
    val savedDisplayPath: String,
    val clipCount: Int,
    val totalBytes: Long
)

object BatchZipExporter {

    private const val BUFFER_SIZE = 64 * 1024

    private val STOP_WORDS = setOf(
        "the", "and", "for", "with", "that", "this", "from", "your", "have", "what",
        "when", "where", "which", "about", "into", "over", "after", "before", "just",
        "like", "very", "here", "there", "their", "they", "them", "will", "would",
        "could", "should", "been", "being", "were", "was", "are", "but", "not",
        "you", "all", "can", "had", "her", "him", "his", "she", "how", "its", "may",
        "more", "new", "now", "old", "one", "our", "out", "see", "two", "way", "who",
        "did", "get", "has", "let", "put", "say", "too", "use", "clip", "video", "moment",
        "short", "shorts", "hai", "aur", "mein", "kar", "ke", "ka", "ki", "ko", "se",
        "par", "bhi", "nahi", "kya", "yeh", "woh", "tha", "thi", "the", "ho", "raha",
        "rhi", "rahi", "wala", "wali", "wale", "iska", "uska", "apna", "liye", "saath"
    )

    suspend fun exportClipsToZip(
        context: Context,
        clips: List<ClipEntity>,
        onProgress: (done: Int, total: Int, message: String) -> Unit = { _, _, _ -> }
    ): Result<BatchZipResult> = withContext(Dispatchers.IO) {
        try {
            val renderedClips = clips.filter { clip ->
                clip.filePath.isNotBlank() && File(clip.filePath).let { it.exists() && it.length() > 0L }
            }
            if (renderedClips.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No rendered clips found to zip. Render at least one clip first.")
                )
            }

            val exportsCacheDir = File(context.cacheDir, "exports").apply { mkdirs() }
            // Clean up old cached batch zips to keep storage tidy
            exportsCacheDir.listFiles()
                ?.filter { it.isFile && it.name.startsWith("clipmint_batch_") && it.extension == "zip" }
                ?.sortedByDescending { it.lastModified() }
                ?.drop(2)
                ?.forEach { runCatching { it.delete() } }

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val zipFileName = "clipmint_batch_${stamp}.zip"
            val tempZipFile = File(exportsCacheDir, zipFileName)
            if (tempZipFile.exists()) tempZipFile.delete()

            val usedBaseNames = mutableSetOf<String>()
            val buffer = ByteArray(BUFFER_SIZE)
            val total = renderedClips.size

            ZipOutputStream(BufferedOutputStream(FileOutputStream(tempZipFile), BUFFER_SIZE)).use { zos ->
                // MP4 video streams are already compressed; level 0 keeps zipping fast & low-CPU
                zos.setLevel(Deflater.NO_COMPRESSION)

                renderedClips.forEachIndexed { index, clip ->
                    val videoFile = File(clip.filePath)
                    val baseName = uniqueBaseName(clip.rank.takeIf { it > 0 } ?: (index + 1), clip.title, usedBaseNames)

                    onProgress(index, total, "Packing ${index + 1}/$total: ${clip.title}")

                    // 1) Add the rendered MP4 video
                    val mp4Entry = ZipEntry("$baseName.mp4")
                    zos.putNextEntry(mp4Entry)
                    FileInputStream(videoFile).use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()

                    // 2) Add the matching .txt file with title, description & hashtags
                    val boostData = videoFile.parentFile?.let { dir ->
                        runCatching { ClipBoostData.loadForClip(dir, clip.id) }.getOrNull()
                    }
                    val txtContent = buildMatchingMetadataText(
                        clip = clip,
                        baseName = baseName,
                        boost = boostData
                    )
                    val txtBytes = txtContent.toByteArray(Charsets.UTF_8)
                    val txtEntry = ZipEntry("$baseName.txt")
                    zos.putNextEntry(txtEntry)
                    zos.write(txtBytes)
                    zos.closeEntry()
                }
            }

            if (!tempZipFile.exists() || tempZipFile.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("ZIP file could not be created."))
            }

            onProgress(total, total, "Saving $zipFileName to Downloads...")
            val savedPath = saveZipToDownloads(context, tempZipFile, zipFileName)

            Result.success(
                BatchZipResult(
                    shareableZipFile = tempZipFile,
                    fileName = zipFileName,
                    savedDisplayPath = savedPath,
                    clipCount = total,
                    totalBytes = tempZipFile.length()
                )
            )
        } catch (t: Throwable) {
            Result.failure(Exception(t.message ?: "Failed to create batch ZIP: ${t.javaClass.simpleName}", t))
        }
    }

    private fun saveZipToDownloads(context: Context, zipFile: File, fileName: String): String {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ClipMint")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        FileInputStream(zipFile).use { input ->
                            input.copyTo(out, BUFFER_SIZE)
                        }
                    } ?: error("Could not open Downloads output stream")
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    "Downloads/ClipMint/$fileName"
                } else {
                    copyToAppExportsFallback(context, zipFile, fileName)
                }
            } else {
                copyToAppExportsFallback(context, zipFile, fileName)
            }
        } catch (_: Throwable) {
            copyToAppExportsFallback(context, zipFile, fileName)
        }
    }

    private fun copyToAppExportsFallback(context: Context, zipFile: File, fileName: String): String {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "ClipMint")
            .apply { mkdirs() }
        val dst = File(dir, fileName)
        if (zipFile.absolutePath != dst.absolutePath) {
            zipFile.copyTo(dst, overwrite = true)
        }
        return "App Downloads/ClipMint/$fileName"
    }

    fun buildZipShareIntent(context: Context, zipFile: File, title: String): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            zipFile
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun formatSizeMb(bytes: Long): String {
        if (bytes <= 0L) return "0 MB"
        val mb = bytes.toDouble() / (1024.0 * 1024.0)
        return if (mb >= 100.0) String.format(Locale.US, "%.0f MB", mb)
        else String.format(Locale.US, "%.1f MB", mb)
    }

    private fun uniqueBaseName(rank: Int, rawTitle: String, used: MutableSet<String>): String {
        val prefix = String.format(Locale.US, "%02d", rank.coerceIn(1, 999))
        val cleaned = rawTitle
            .replace(Regex("""[^\p{L}\p{N}\s_-]"""), "")
            .trim()
            .replace(Regex("""\s+"""), "_")
            .take(48)
            .trim('_', '-')
            .ifBlank { "clip" }
        var candidate = "${prefix}_$cleaned"
        var suffix = 2
        while (!used.add(candidate.lowercase(Locale.US))) {
            candidate = "${prefix}_${cleaned}_$suffix"
            suffix++
        }
        return candidate
    }

    private fun buildMatchingMetadataText(
        clip: ClipEntity,
        baseName: String,
        boost: ClipBoostData?
    ): String = buildString {
        val hasBoost = boost != null && boost.hasContent
        val primaryTitle = if (hasBoost && boost!!.youtubeShorts.title.isNotBlank()) {
            boost.youtubeShorts.title
        } else {
            clip.title.ifBlank { baseName }
        }
        val durationSec = (clip.endSeconds - clip.startSeconds).coerceAtLeast(0.0)
        val fallbackHashtags = buildSmartHashtags(clip.title, clip.reason, clip.layout)

        appendLine("FILE: $baseName.mp4")
        appendLine("TITLE: $primaryTitle")
        appendLine()

        if (clip.reason.isNotBlank()) {
            appendLine("SUMMARY / HOOK:")
            appendLine(clip.reason.trim())
            appendLine()
        }

        if (hasBoost && boost != null) {
            if (boost.youtubeShorts.title.isNotBlank() || boost.youtubeShorts.hashtags.isNotEmpty()) {
                appendLine("--- YOUTUBE SHORTS ---")
                if (boost.youtubeShorts.title.isNotBlank()) appendLine("Title: ${boost.youtubeShorts.title}")
                if (boost.youtubeShorts.altTitles.isNotEmpty()) {
                    appendLine("Alt Titles: ${boost.youtubeShorts.altTitles.joinToString(" | ")}")
                }
                if (boost.youtubeShorts.description.isNotBlank()) {
                    appendLine("Description: ${boost.youtubeShorts.description}")
                }
                val ytTags = boost.youtubeShorts.hashtags.ifEmpty { fallbackHashtags }
                appendLine("Hashtags: ${ytTags.joinToString(" ")}")
                if (boost.youtubeShorts.pinnedComment.isNotBlank()) {
                    appendLine("Pinned Comment: ${boost.youtubeShorts.pinnedComment}")
                }
                appendLine()
            }

            if (boost.instagramReels.title.isNotBlank() || boost.instagramReels.hashtags.isNotEmpty()) {
                appendLine("--- INSTAGRAM REELS ---")
                if (boost.instagramReels.title.isNotBlank()) appendLine("Caption: ${boost.instagramReels.title}")
                if (boost.instagramReels.description.isNotBlank()) {
                    appendLine(boost.instagramReels.description)
                }
                val igTags = boost.instagramReels.hashtags.ifEmpty { fallbackHashtags }
                appendLine("Hashtags: ${igTags.joinToString(" ")}")
                appendLine()
            }

            if (boost.tiktok.title.isNotBlank() || boost.tiktok.hashtags.isNotEmpty()) {
                appendLine("--- TIKTOK ---")
                if (boost.tiktok.title.isNotBlank()) appendLine("Caption: ${boost.tiktok.title}")
                if (boost.tiktok.description.isNotBlank()) {
                    appendLine(boost.tiktok.description)
                }
                val ttTags = boost.tiktok.hashtags.ifEmpty { fallbackHashtags }
                appendLine("Hashtags: ${ttTags.joinToString(" ")}")
                appendLine()
            }
        } else {
            appendLine("HASHTAGS:")
            appendLine(fallbackHashtags.joinToString(" "))
            appendLine()
        }

        appendLine("--- CLIP INFO ---")
        appendLine("Rank: #${clip.rank}")
        appendLine(String.format(Locale.US, "Score: %.0f/100 (Hook %.0f • Energy %.0f)", clip.finalScore, clip.hookScore, clip.energyScore))
        appendLine(String.format(Locale.US, "Duration: %.1fs (%.1fs – %.1fs)", durationSec, clip.startSeconds, clip.endSeconds))
        appendLine("Layout: ${clip.layout}")
    }.trimEnd() + "\n"

    internal fun buildSmartHashtags(title: String, reason: String, layout: String): List<String> {
        val tags = linkedSetOf<String>()
        val sourceWords = "$title $reason"
            .lowercase(Locale.US)
            .replace(Regex("""[^a-z0-9\s]"""), " ")
            .split(Regex("""\s+"""))
            .filter { it.length >= 4 && it !in STOP_WORDS && !it.all { c -> c.isDigit() } }

        for (w in sourceWords) {
            if (tags.size >= 5) break
            tags.add("#$w")
        }

        if (layout.equals("split", ignoreCase = true) || layout.equals("stream", ignoreCase = true)) {
            tags.add("#gaming")
            tags.add("#stream")
        }

        listOf("#shorts", "#reels", "#tiktok", "#viral", "#fyp").forEach { base ->
            tags.add(base)
        }
        return tags.take(10)
    }
}
