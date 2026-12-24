package com.example.core.render

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.boost.ClipBoostData
import com.example.core.media.AppStorage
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
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class BatchZipResult(
    val shareableZipFile: File,
    val fileName: String,
    val savedDisplayPath: String,
    val clipCount: Int,
    val totalBytes: Long,
    val savedToDownloads: Boolean = false
)

internal data class ZipClipPack(
    val clip: ClipEntity,
    val videoFile: File,
    val baseName: String,
    val boost: ClipBoostData?
)

object BatchZipExporter {

    private const val BUFFER_SIZE = 64 * 1024
    internal const val COMBINED_METADATA_FILE = "titles_descriptions_hashtags.txt"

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
        var tempPartFile: File? = null
        try {
            val renderedClips = clips.filter { clip ->
                clip.filePath.isNotBlank() && File(clip.filePath).let { it.exists() && it.length() > 0L }
            }
            if (renderedClips.isEmpty()) {
                return@withContext Result.failure(
                    IllegalStateException("No rendered clips found to zip. Render at least one clip first.")
                )
            }

            // Build ZIP directly inside Android/media/<pkg>/exports/ so it never runs out of small
            // internal cacheDir space and stays visible/deletable without Shizuku.
            val exportsDir = AppStorage.exportsDir(context)
            pruneOldZipFiles(exportsDir, keepNewest = 2)
            pruneOldZipFiles(File(context.cacheDir, "exports"), keepNewest = 0)

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val zipFileName = "clipmint_batch_${stamp}.zip"
            val finalZipFile = File(exportsDir, zipFileName)
            tempPartFile = File(exportsDir, "$zipFileName.part")
            if (tempPartFile.exists()) tempPartFile.delete()
            if (finalZipFile.exists()) finalZipFile.delete()

            val usedBaseNames = mutableSetOf<String>()
            val packs = renderedClips.mapIndexed { index, clip ->
                val videoFile = File(clip.filePath)
                val baseName = uniqueBaseName(clip.rank.takeIf { it > 0 } ?: (index + 1), clip.title, usedBaseNames)
                val boostData = videoFile.parentFile?.let { dir ->
                    runCatching { ClipBoostData.loadForClip(dir, clip.id) }.getOrNull()
                }
                ZipClipPack(
                    clip = clip,
                    videoFile = videoFile,
                    baseName = baseName,
                    boost = boostData
                )
            }

            writeZipArchive(
                targetZipFile = tempPartFile,
                packs = packs,
                onProgress = onProgress
            )

            if (!tempPartFile.exists() || tempPartFile.length() == 0L) {
                return@withContext Result.failure(IllegalStateException("ZIP file could not be created."))
            }

            if (!tempPartFile.renameTo(finalZipFile)) {
                tempPartFile.copyTo(finalZipFile, overwrite = true)
                tempPartFile.delete()
            }
            tempPartFile = null

            val total = packs.size
            onProgress(total, total, "Saving $zipFileName to Downloads...")
            val (savedPath, savedToDownloads) = saveZipToDownloads(context, finalZipFile, zipFileName)

            Result.success(
                BatchZipResult(
                    shareableZipFile = finalZipFile,
                    fileName = zipFileName,
                    savedDisplayPath = savedPath,
                    clipCount = total,
                    totalBytes = finalZipFile.length(),
                    savedToDownloads = savedToDownloads
                )
            )
        } catch (t: Throwable) {
            tempPartFile?.let { runCatching { it.delete() } }
            Result.failure(Exception(t.message ?: "Failed to create batch ZIP: ${t.javaClass.simpleName}", t))
        }
    }

    suspend fun copyZipToUri(context: Context, zipFile: File, targetUri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            try {
                if (!zipFile.exists() || zipFile.length() == 0L) {
                    return@withContext Result.failure(IllegalStateException("ZIP file is missing. Create it again."))
                }
                context.contentResolver.openOutputStream(targetUri, "w")?.use { out ->
                    FileInputStream(zipFile).use { input ->
                        input.copyTo(out, BUFFER_SIZE)
                    }
                    out.flush()
                } ?: return@withContext Result.failure(IllegalStateException("Could not open selected folder."))
                Result.success(Unit)
            } catch (t: Throwable) {
                Result.failure(Exception(t.message ?: "Could not save ZIP to selected folder.", t))
            }
        }

    internal fun writeZipArchive(
        targetZipFile: File,
        packs: List<ZipClipPack>,
        onProgress: (done: Int, total: Int, message: String) -> Unit = { _, _, _ -> }
    ) {
        val buffer = ByteArray(BUFFER_SIZE)
        val total = packs.size
        val combinedSections = mutableListOf<String>()

        ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZipFile), BUFFER_SIZE)).use { zos ->
            zos.setLevel(Deflater.DEFAULT_COMPRESSION)

            packs.forEachIndexed { index, pack ->
                onProgress(index, total, "Packing ${index + 1}/$total: ${pack.clip.title}")

                // 1) Add the rendered MP4 as standard STORED entry (method 0 with CRC32) so every
                //    Android/Windows/macOS unzipper extracts it cleanly and fast without double-compression.
                val (size, crcValue) = computeFileSizeAndCrc(pack.videoFile, buffer)
                val mp4Entry = ZipEntry("${pack.baseName}.mp4").apply {
                    method = ZipEntry.STORED
                    this.size = size
                    compressedSize = size
                    crc = crcValue
                }
                zos.putNextEntry(mp4Entry)
                FileInputStream(pack.videoFile).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                    }
                }
                zos.closeEntry()

                // 2) Add the matching per-clip .txt with Title, Description & Hashtags
                val txtContent = buildMatchingMetadataText(
                    clip = pack.clip,
                    baseName = pack.baseName,
                    boost = pack.boost
                )
                combinedSections.add(txtContent.trim())
                val txtBytes = txtContent.toByteArray(Charsets.UTF_8)
                val txtEntry = ZipEntry("${pack.baseName}.txt").apply {
                    method = ZipEntry.DEFLATED
                }
                zos.putNextEntry(txtEntry)
                zos.write(txtBytes)
                zos.closeEntry()
            }

            // 3) Add one combined .txt listing Title, Description & Hashtags for all clips in the ZIP
            val combinedBytes = buildCombinedMetadataText(combinedSections).toByteArray(Charsets.UTF_8)
            val combinedEntry = ZipEntry(COMBINED_METADATA_FILE).apply {
                method = ZipEntry.DEFLATED
            }
            zos.putNextEntry(combinedEntry)
            zos.write(combinedBytes)
            zos.closeEntry()
        }
    }

    private fun computeFileSizeAndCrc(file: File, buffer: ByteArray): Pair<Long, Long> {
        val crc = CRC32()
        var totalBytes = 0L
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                crc.update(buffer, 0, read)
                totalBytes += read
            }
        }
        return totalBytes to crc.value
    }

    private fun pruneOldZipFiles(dir: File, keepNewest: Int) {
        if (!dir.exists()) return
        dir.listFiles()
            ?.filter {
                it.isFile && it.name.startsWith("clipmint_batch_") &&
                    (it.extension == "zip" || it.extension == "part")
            }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(keepNewest)
            ?.forEach { runCatching { it.delete() } }
    }

    private fun saveZipToDownloads(context: Context, zipFile: File, fileName: String): Pair<String, Boolean> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            var insertedUri: Uri? = null
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ClipMint")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                insertedUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (insertedUri != null) {
                    resolver.openOutputStream(insertedUri)?.use { out ->
                        FileInputStream(zipFile).use { input ->
                            input.copyTo(out, BUFFER_SIZE)
                        }
                        out.flush()
                    } ?: error("Could not open Downloads output stream")
                    val publishValues = ContentValues().apply {
                        put(MediaStore.Downloads.IS_PENDING, 0)
                    }
                    resolver.update(insertedUri, publishValues, null, null)
                    return "Downloads/ClipMint/$fileName" to true
                }
            } catch (_: Throwable) {
                insertedUri?.let { uri -> runCatching { resolver.delete(uri, null, null) } }
            }
        }
        // Fallback already lives in Android/media/<pkg>/exports/ (browsable without Shizuku)
        return "${AppStorage.displayMediaPath(context)}exports/$fileName" to false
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

    internal fun uniqueBaseName(rank: Int, rawTitle: String, used: MutableSet<String>): String {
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

    internal fun buildCombinedMetadataText(sections: List<String>): String = buildString {
        appendLine("CLIPMINT EXPORT — TITLES, DESCRIPTIONS & HASHTAGS")
        appendLine("Total clips: ${sections.size}")
        appendLine("=".repeat(52))
        appendLine()
        sections.forEachIndexed { idx, section ->
            if (idx > 0) {
                appendLine()
                appendLine("-".repeat(52))
                appendLine()
            }
            appendLine(section)
        }
    }.trimEnd() + "\n"

    internal fun buildMatchingMetadataText(
        clip: ClipEntity,
        baseName: String,
        boost: ClipBoostData?
    ): String = buildString {
        val hasBoost = boost != null && boost.hasContent
        val primaryTitle = if (hasBoost && boost!!.youtubeShorts.title.isNotBlank()) {
            boost.youtubeShorts.title.trim()
        } else {
            clip.title.trim().ifBlank { baseName }
        }
        val fallbackHashtags = buildSmartHashtags(clip.title, clip.reason, clip.layout)
        val primaryDescription = when {
            hasBoost && boost!!.youtubeShorts.description.isNotBlank() -> boost.youtubeShorts.description.trim()
            clip.reason.isNotBlank() -> clip.reason.trim()
            else -> "$primaryTitle — watch till the end!"
        }
        val primaryHashtags = when {
            hasBoost && boost!!.youtubeShorts.hashtags.isNotEmpty() -> boost.youtubeShorts.hashtags
            else -> fallbackHashtags
        }
        val durationSec = (clip.endSeconds - clip.startSeconds).coerceAtLeast(0.0)

        appendLine("FILE: $baseName.mp4")
        appendLine("TITLE: $primaryTitle")
        appendLine()
        appendLine("DESCRIPTION:")
        appendLine(primaryDescription)
        appendLine()
        appendLine("HASHTAGS:")
        appendLine(primaryHashtags.joinToString(" "))
        appendLine()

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
                    appendLine("Description: ${boost.instagramReels.description}")
                }
                val igTags = boost.instagramReels.hashtags.ifEmpty { fallbackHashtags }
                appendLine("Hashtags: ${igTags.joinToString(" ")}")
                appendLine()
            }

            if (boost.tiktok.title.isNotBlank() || boost.tiktok.hashtags.isNotEmpty()) {
                appendLine("--- TIKTOK ---")
                if (boost.tiktok.title.isNotBlank()) appendLine("Caption: ${boost.tiktok.title}")
                if (boost.tiktok.description.isNotBlank()) {
                    appendLine("Description: ${boost.tiktok.description}")
                }
                val ttTags = boost.tiktok.hashtags.ifEmpty { fallbackHashtags }
                appendLine("Hashtags: ${ttTags.joinToString(" ")}")
                appendLine()
            }
        }

        appendLine("--- CLIP INFO ---")
        appendLine("Rank: #${clip.rank}")
        appendLine(String.format(Locale.US, "Score: %d/100 (Hook %d • Energy %d)", clip.finalScore, clip.hookScore, clip.energyScore))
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
