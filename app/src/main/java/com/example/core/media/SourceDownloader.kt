package com.example.core.media

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.model.ChannelVideoItem
import com.example.data.model.VideoQuality
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class DownloadOutcome(
    val title: String,
    val videoFile: File,
    val liveChatFile: File? = null
)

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

    fun hasCookiesFile(context: Context): Boolean {
        val f = getCookiesFile(context)
        return f.exists() && f.length() > 10L
    }

    suspend fun importCookiesFromUri(context: Context, uri: Uri): Result<File> =
        withContext(Dispatchers.IO) {
            try {
                val dest = getCookiesFile(context)
                context.contentResolver.openInputStream(uri)?.use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output, bufferSize = 16 * 1024)
                    }
                } ?: return@withContext Result.failure(IllegalStateException("Could not open cookies file."))
                Result.success(dest)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchChannelVideos(
        context: Context,
        channelUrl: String,
        limit: Int = 20
    ): Result<List<ChannelVideoItem>> = withContext(Dispatchers.IO) {
        val (initOk, initErr) = MediaEngineManager.ensureInitialized(context)
        if (!initOk && initErr?.contains("yt-dlp init") == true) {
            return@withContext Result.failure(IllegalStateException(initErr))
        }
        try {
            val request = YoutubeDLRequest(channelUrl.trim()).apply {
                addOption("--flat-playlist")
                addOption("--dump-json")
                addOption("--playlist-end", limit.toString())
                addOption("--no-warnings")
                if (hasCookiesFile(context)) {
                    addOption("--cookies", getCookiesFile(context).absolutePath)
                }
            }
            val response = YoutubeDL.getInstance().execute(request, "channel_fetch")
            val items = buildList {
                response.out.lineSequence().forEach { line ->
                    val trimmed = line.trim()
                    if (!trimmed.startsWith("{")) return@forEach
                    try {
                        val obj = JSONObject(trimmed)
                        val id = obj.optString("id").orEmpty()
                        val title = obj.optString("title").ifBlank { "Video $id" }
                        val rawUrl = obj.optString("url").orEmpty()
                        val finalUrl = when {
                            rawUrl.startsWith("http") -> rawUrl
                            id.isNotBlank() -> "https://www.youtube.com/watch?v=$id"
                            else -> ""
                        }
                        if (finalUrl.isNotBlank()) {
                            add(
                                ChannelVideoItem(
                                    id = id.ifBlank { finalUrl },
                                    title = title,
                                    url = finalUrl,
                                    durationSeconds = obj.optLong("duration", -1L).takeIf { it > 0L },
                                    uploadDate = obj.optString("upload_date").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    } catch (_: Exception) {
                        // Skip non-JSON line
                    }
                }
            }
            if (items.isEmpty()) {
                Result.failure(IllegalStateException("No videos found at that channel URL."))
            } else {
                Result.success(items)
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Failed to load channel: ${e.message?.take(160)}"))
        }
    }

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

        // Reuse existing downloaded source if present and non-empty
        val existingVideo = findDownloadedVideo(outputDir)
        if (existingVideo != null) {
            val savedTitle = File(outputDir, "title.txt").takeIf { it.exists() }?.readText()?.trim()
                ?.ifBlank { existingVideo.nameWithoutExtension } ?: existingVideo.nameWithoutExtension
            onLog("Reusing downloaded source: ${existingVideo.name}")
            return@withContext Result.success(
                DownloadOutcome(savedTitle, existingVideo, findLiveChatFile(outputDir))
            )
        }

        val (initOk, initErr) = MediaEngineManager.ensureInitialized(context)
        if (!initOk && initErr?.contains("yt-dlp init") == true) {
            return@withContext Result.failure(IllegalStateException(initErr))
        }

        val formatSpec = when (quality.maxHeight) {
            null -> "bestvideo+bestaudio/best"
            else -> "bestvideo[vcodec^=avc][height<=${quality.maxHeight}]+bestaudio[acodec^=mp4a]/" +
                "best[ext=mp4][height<=${quality.maxHeight}]/" +
                "best[height<=${quality.maxHeight}]/best"
        }

        // Fetch title cleanly first (best effort)
        val fetchedTitle = fetchTitleQuick(context, url) ?: "Video"
        File(outputDir, "title.txt").writeText(fetchedTitle)

        // Try default first, then modern supported player clients, then cookies.txt if present
        val strategies = buildList {
            if (hasCookiesFile(context)) {
                add(Pair("youtube:player_client=web,mweb", true))
            }
            add(Pair<String?, Boolean>(null, false))
            add(Pair("youtube:player_client=android_vr", false))
            add(Pair("youtube:player_client=ios", false))
            add(Pair("youtube:player_client=mweb", false))
            add(Pair("youtube:player_client=tv", false))
        }

        var lastError = "Download failed."
        var sawBotCheck = false
        for ((index, strategy) in strategies.withIndex()) {
            val (extractorArgs, useCookies) = strategy
            onLog(
                when {
                    extractorArgs == null -> "Downloading (${quality.label})..."
                    useCookies -> "Trying with saved YouTube cookies..."
                    else -> "Retrying with $extractorArgs..."
                }
            )
            try {
                val request = YoutubeDLRequest(url.trim()).apply {
                    addOption("-f", formatSpec)
                    addOption("--merge-output-format", "mp4")
                    addOption("-o", File(outputDir, "source.%(ext)s").absolutePath)
                    addOption("--no-playlist")
                    addOption("--no-warnings")
                    addOption("--write-subs")
                    addOption("--sub-langs", "live_chat")
                    addOption("--newline")
                    if (extractorArgs != null) {
                        addOption("--extractor-args", extractorArgs)
                    }
                    if (useCookies && hasCookiesFile(context)) {
                        addOption("--cookies", getCookiesFile(context).absolutePath)
                    }
                }
                YoutubeDL.getInstance().execute(request, processId) { progress, etaInSeconds, line ->
                    val pct = progress.toInt().coerceIn(0, 100)
                    onProgress(pct, etaInSeconds, line)
                }
                val videoFile = findDownloadedVideo(outputDir)
                if (videoFile != null) {
                    onLog("Download complete: ${videoFile.name} (${videoFile.length() / (1024 * 1024)} MB)")
                    return@withContext Result.success(
                        DownloadOutcome(fetchedTitle, videoFile, findLiveChatFile(outputDir))
                    )
                } else {
                    lastError = "yt-dlp finished but no video file was created."
                }
            } catch (e: Exception) {
                val rawMsg = e.message.orEmpty()
                val errorLine = rawMsg.lineSequence()
                    .firstOrNull { it.trim().startsWith("ERROR:", ignoreCase = true) }
                    ?.trim()
                    ?: rawMsg.take(220).ifBlank { "yt-dlp download error" }
                lastError = errorLine
                onLog("Attempt ${index + 1} failed: $errorLine")
                val needsAuth = rawMsg.contains("Sign in to confirm", ignoreCase = true) ||
                    rawMsg.contains("not a bot", ignoreCase = true) ||
                    rawMsg.contains("cookies", ignoreCase = true)
                if (needsAuth) sawBotCheck = true
                if (!needsAuth && index >= 2) break
            }
        }
        val finalMessage = if (sawBotCheck) {
            "YouTube requested sign-in (bot check). Tap 'Sign in to YouTube' to save cookies locally, import a cookies.txt file, or test with a Local video."
        } else {
            lastError
        }
        Result.failure(IllegalStateException(finalMessage))
    }

    /**
     * Exports cookies from Android WebView CookieManager into Netscape cookies.txt format
     * so yt-dlp can read them via --cookies.
     */
    suspend fun exportWebViewCookies(context: Context): Result<File> = withContext(Dispatchers.IO) {
        try {
            val cm = android.webkit.CookieManager.getInstance()
            cm.flush()
            val domains = listOf(
                "https://www.youtube.com" to ".youtube.com",
                "https://m.youtube.com" to ".youtube.com",
                "https://www.google.com" to ".google.com",
                "https://accounts.google.com" to ".google.com"
            )
            val seen = LinkedHashSet<String>()
            val sb = StringBuilder()
            sb.appendLine("# Netscape HTTP Cookie File")
            sb.appendLine("# Exported locally by ClipMint")
            val expiry = (System.currentTimeMillis() / 1000L) + 365L * 24L * 3600L

            var count = 0
            for ((url, host) in domains) {
                val cookieHeader = cm.getCookie(url) ?: continue
                cookieHeader.split(";").forEach { part ->
                    val eq = part.indexOf('=')
                    if (eq <= 0) return@forEach
                    val name = part.substring(0, eq).trim()
                    val value = part.substring(eq + 1).trim()
                    if (name.isEmpty()) return@forEach
                    val key = "$host|$name"
                    if (seen.add(key)) {
                        sb.appendLine("$host\tTRUE\t/\tTRUE\t$expiry\t$name\t$value")
                        count++
                    }
                }
            }
            if (count == 0) {
                return@withContext Result.failure(
                    IllegalStateException("No YouTube cookies found yet. Finish signing in first.")
                )
            }
            val dest = getCookiesFile(context)
            dest.writeText(sb.toString())
            Result.success(dest)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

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
        try {
            YoutubeDL.getInstance().destroyProcessById(processId)
        } catch (_: Exception) {
            // Ignore
        }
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

    private fun fetchTitleQuick(context: Context, url: String): String? = try {
        val req = YoutubeDLRequest(url.trim()).apply {
            addOption("--get-title")
            addOption("--no-playlist")
            addOption("--no-warnings")
            if (hasCookiesFile(context)) addOption("--cookies", getCookiesFile(context).absolutePath)
        }
        YoutubeDL.getInstance().execute(req, "title_probe").out
            .lineSequence().firstOrNull { it.isNotBlank() }?.trim()
    } catch (_: Exception) {
        null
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
