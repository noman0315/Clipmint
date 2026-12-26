package com.example.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.ChannelVideoItem
import com.example.data.model.VideoQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class DownloadOutcome(
    val title: String,
    val videoFile: File,
    val liveChatFile: File? = null
)

/**
 * Local video importer. yt-dlp / URL downloading has been removed in this lightweight build
 * to significantly reduce APK size; local videos (and optional .SRT/.VTT subtitles) work directly.
 */
object SourceDownloader {
    private val channelPattern = Regex(
        """youtube\.com/(?:@[^/?]+|channel/[^/?]+|c/[^/?]+|user/[^/?]+)(?:/(?:videos|streams|shorts))?/?(?:\?.*)?$""",
        RegexOption.IGNORE_CASE
    )

    fun isChannelUrl(url: String): Boolean = channelPattern.containsMatchIn(url.trim())

    fun looksLikeUrl(input: String): Boolean {
        val t = input.trim()
        return t.startsWith("http://", ignoreCase = true) || t.startsWith("https://", ignoreCase = true)
    }

    fun getCookiesFile(context: Context): File = File(context.noBackupFilesDir, "cookies.txt")

    fun hasCookiesFile(context: Context): Boolean = false

    suspend fun importCookiesFromUri(context: Context, uri: Uri): Result<File> =
        Result.failure(IllegalStateException("YouTube downloader (yt-dlp) is removed in this lightweight build."))

    suspend fun fetchChannelVideos(
        context: Context,
        channelUrl: String,
        limit: Int = 20
    ): Result<List<ChannelVideoItem>> =
        Result.failure(IllegalStateException("YouTube channel fetching (yt-dlp) is removed in this lightweight build. Pick a local video instead."))

    suspend fun downloadVideo(
        context: Context,
        url: String,
        quality: VideoQuality,
        outputDir: File,
        processId: String,
        onLog: (String) -> Unit,
        onProgress: (percent: Int, etaSeconds: Long, line: String) -> Unit
    ): Result<DownloadOutcome> = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        // Reuse existing downloaded source if an older run already has one
        val existingVideo = findDownloadedVideo(outputDir)
        if (existingVideo != null) {
            val savedTitle = File(outputDir, "title.txt").takeIf { it.exists() }?.readText()?.trim()
                ?.ifBlank { existingVideo.nameWithoutExtension } ?: existingVideo.nameWithoutExtension
            onLog("Reusing existing source video: ${existingVideo.name}")
            return@withContext Result.success(
                DownloadOutcome(savedTitle, existingVideo, findLiveChatFile(outputDir))
            )
        }
        Result.failure(
            IllegalStateException("URL downloader (yt-dlp) was removed to shrink app size. Please select a local video file instead.")
        )
    }

    suspend fun exportWebViewCookies(context: Context): Result<File> =
        Result.failure(IllegalStateException("YouTube sign-in / yt-dlp is removed in this lightweight build."))

    suspend fun copyLocalVideo(
        context: Context,
        uri: Uri,
        outputDir: File,
        onLog: (String) -> Unit
    ): Result<DownloadOutcome> = withContext(Dispatchers.IO) {
        outputDir.mkdirs()
        val displayName = resolveDisplayName(context, uri) ?: "local_video.mp4"
        val ext = displayName.substringAfterLast('.', "mp4").lowercase()
            .takeIf { it in setOf("mp4", "mkv", "webm", "mov") } ?: "mp4"
        val dest = File(outputDir, "source.$ext")
        val title = displayName.substringBeforeLast('.').ifBlank { "Local video" }
        File(outputDir, "title.txt").writeText(title)

        if (dest.exists() && dest.length() > 1024L) {
            onLog("Reusing copied local video: ${dest.name}")
            return@withContext Result.success(DownloadOutcome(title, dest, null))
        }

        try {
            onLog("Importing local video: $displayName")
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                }
            } ?: return@withContext Result.failure(IllegalStateException("Cannot read selected video file."))
            onLog("Imported ${dest.length() / (1024 * 1024)} MB")
            Result.success(DownloadOutcome(title, dest, null))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Failed to import video: ${e.message}"))
        }
    }

    fun cancel(processId: String) {
        // No-op: yt-dlp downloader removed in lightweight local-video build
    }

    private fun findDownloadedVideo(dir: File): File? =
        dir.listFiles()
            ?.filter {
                it.isFile && it.name.startsWith("source.") &&
                    it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov") &&
                    it.length() > 1024L
            }
            ?.maxByOrNull { it.length() }

    private fun findLiveChatFile(dir: File): File? =
        dir.listFiles()?.firstOrNull {
            it.isFile && it.name.contains("live_chat", ignoreCase = true) && it.length() > 0L
        }

    private fun resolveDisplayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
    } catch (_: Exception) {
        null
    }
}
