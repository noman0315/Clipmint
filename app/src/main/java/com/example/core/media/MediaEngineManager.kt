package com.example.core.media

import android.content.Context
import com.example.data.model.SelfTestReport
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

data class FfmpegResult(
    val exitCode: Int,
    val output: String,
    val cancelled: Boolean = false
)

sealed interface YtDlpUpdateResult {
    data class Updated(val message: String) : YtDlpUpdateResult
    data class AlreadyLatest(val message: String) : YtDlpUpdateResult
    data class Failed(val message: String) : YtDlpUpdateResult
}

/**
 * Wraps io.github.junkfood02.youtubedl-android (yt-dlp + bundled ffmpeg).
 * Handles Android W^X / LD_LIBRARY_PATH resolution properly, drains stdout/stderr
 * on a worker thread to prevent pipe deadlocks on -filters/-encoders, and supports
 * progress parsing, cancellation, and yt-dlp updates.
 */
object MediaEngineManager {
    private val activeProcesses = ConcurrentHashMap<String, Process>()
    private val timeRegex: Pattern = Pattern.compile("time=(\\d+):(\\d+):(\\d+(?:\\.\\d+)?)")

    @Volatile
    private var initialized = false

    @Volatile
    private var lastWorkingFfmpegPath: String? = null

    suspend fun ensureInitialized(context: Context): Pair<Boolean, String?> =
        withContext(Dispatchers.IO) {
            if (initialized) return@withContext true to null
            val appCtx = context.applicationContext
            var ytErr: String? = null
            var ffErr: String? = null
            try {
                YoutubeDL.getInstance().init(appCtx)
            } catch (e: Exception) {
                ytErr = "yt-dlp init: ${e.message}"
            }
            try {
                FFmpeg.getInstance().init(appCtx)
            } catch (e: Exception) {
                ffErr = "FFmpeg init: ${e.message}"
            }
            val ok = ytErr == null && ffErr == null
            if (ok) initialized = true
            val combinedErr = listOfNotNull(ytErr, ffErr).joinToString(" | ").ifBlank { null }
            ok to combinedErr
        }

    fun getFfmpegCandidates(context: Context): List<File> {
        val nativeDir = File(context.applicationInfo.nativeLibraryDir)
        val noBackup = context.noBackupFilesDir
        val files = context.filesDir
        val list = mutableListOf<File>()

        lastWorkingFfmpegPath?.let { path ->
            val cached = File(path)
            if (cached.exists()) list.add(cached)
        }

        // Prefer read-only nativeLibraryDir (allowed under Android 10+ W^X SELinux)
        list.add(File(nativeDir, "libffmpeg.so"))
        list.add(File(nativeDir, "ffmpeg"))

        // Extracted package locations used by youtubedl-android
        list.add(File(noBackup, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"))
        list.add(File(files, "youtubedl-android/packages/ffmpeg/usr/bin/ffmpeg"))

        return list.distinctBy { it.absolutePath }.filter { it.exists() }
    }

    fun locateFfmpegBinary(context: Context): File? {
        val candidates = getFfmpegCandidates(context)
        return candidates.firstOrNull { it.canExecute() } ?: candidates.firstOrNull()
    }

    private fun buildLibraryPath(context: Context, binary: File): String {
        val paths = linkedSetOf<String>()
        // 1. App nativeLibraryDir (always readable/executable on Android)
        context.applicationInfo.nativeLibraryDir?.takeIf { it.isNotBlank() }?.let { paths.add(it) }

        // 2. youtubedl-android ffmpeg & python shared libraries
        val baseDirs = listOf(context.noBackupFilesDir, context.filesDir)
        for (base in baseDirs) {
            listOf(
                "youtubedl-android/packages/ffmpeg/usr/lib",
                "youtubedl-android/packages/python/usr/lib",
                "youtubedl-android/packages/ffmpeg/usr/bin"
            ).forEach { rel ->
                val dir = File(base, rel)
                if (dir.exists()) paths.add(dir.absolutePath)
            }
        }

        // 3. Binary's parent and sibling lib dir (e.g. ../lib)
        binary.parentFile?.let { parent ->
            paths.add(parent.absolutePath)
            val siblingLib = File(parent.parentFile ?: parent, "lib")
            if (siblingLib.exists()) paths.add(siblingLib.absolutePath)
        }

        return paths.joinToString(":")
    }

    suspend fun runSelfTest(context: Context): SelfTestReport = withContext(Dispatchers.IO) {
        val logBuilder = StringBuilder()
        val appCtx = context.applicationContext

        val (initOk, initErr) = ensureInitialized(appCtx)
        var ytDlpVersion = ""
        if (initOk || initErr?.contains("yt-dlp init") != true) {
            ytDlpVersion = try {
                YoutubeDL.getInstance().version(appCtx).orEmpty()
            } catch (e: Exception) {
                logBuilder.appendLine("yt-dlp version check failed: ${e.message}")
                ""
            }
        }
        val ytOk = ytDlpVersion.isNotBlank() || initOk
        logBuilder.appendLine("yt-dlp ok=$ytOk version=${ytDlpVersion.ifBlank { "unknown" }}")
        if (initErr != null) logBuilder.appendLine("Init note: $initErr")

        val nativeDir = File(appCtx.applicationInfo.nativeLibraryDir)
        val nativeEntries = nativeDir.listFiles()
            ?.map { it.name }
            ?.filter { it.contains("ffmpeg", ignoreCase = true) || it.contains("av", ignoreCase = true) || it.contains("python", ignoreCase = true) }
            ?.sorted()
            .orEmpty()
        logBuilder.appendLine("nativeLibraryDir=${nativeDir.absolutePath}")
        logBuilder.appendLine("Matching libs: ${if (nativeEntries.isEmpty()) "none" else nativeEntries.joinToString(", ")}")

        val candidates = getFfmpegCandidates(appCtx)
        if (candidates.isEmpty()) {
            logBuilder.appendLine("FFmpeg binary not found in any expected location.")
            return@withContext SelfTestReport(
                completed = true,
                checkedAtMillis = System.currentTimeMillis(),
                ytDlpInitialized = ytOk,
                ytDlpVersion = ytDlpVersion,
                ytDlpError = initErr,
                ffmpegFound = false,
                ffmpegError = "Bundled FFmpeg binary not found. Media3 Transformer fallback will be used.",
                rawDetails = logBuilder.toString().trim()
            )
        }

        // Try each candidate until one runs `-version` cleanly
        var workingBinary: File? = null
        var firstVersionLine = ""
        var lastError = ""
        for (candidate in candidates) {
            if (!candidate.canExecute()) {
                try {
                    candidate.setExecutable(true, false)
                } catch (_: Exception) {
                    // May fail on read-only FS; continue
                }
            }
            val ldPath = buildLibraryPath(appCtx, candidate)
            logBuilder.appendLine("Trying: ${candidate.absolutePath} (canExec=${candidate.canExecute()})")
            val res = execBinary(candidate, ldPath, listOf("-hide_banner", "-version"), timeoutSec = 10)
            if (res.exitCode == 0) {
                workingBinary = candidate
                lastWorkingFfmpegPath = candidate.absolutePath
                firstVersionLine = res.output.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                logBuilder.appendLine("SUCCESS: $firstVersionLine")
                break
            } else {
                val snippet = res.output.lineSequence().take(4).joinToString(" | ").ifBlank { "exit ${res.exitCode}" }
                lastError = "exit ${res.exitCode}: $snippet"
                logBuilder.appendLine("FAILED ($lastError)")
            }
        }

        if (workingBinary == null) {
            return@withContext SelfTestReport(
                completed = true,
                checkedAtMillis = System.currentTimeMillis(),
                ytDlpInitialized = ytOk,
                ytDlpVersion = ytDlpVersion,
                ytDlpError = initErr,
                ffmpegFound = false,
                ffmpegPath = candidates.first().absolutePath,
                ffmpegError = "FFmpeg could not execute ($lastError). Media3 Transformer fallback will be used.",
                rawDetails = logBuilder.toString().trim()
            )
        }

        val ldPath = buildLibraryPath(appCtx, workingBinary)
        val filtersRes = execBinary(workingBinary, ldPath, listOf("-hide_banner", "-filters"), timeoutSec = 15)
        val hasSubtitles = Regex("""\bsubtitles\b""").containsMatchIn(filtersRes.output)
        val hasAss = Regex("""\s+ass\s+""").containsMatchIn(filtersRes.output)
        logBuilder.appendLine("Filters exit=${filtersRes.exitCode} len=${filtersRes.output.length} subtitles=$hasSubtitles ass=$hasAss")

        val encodersRes = execBinary(workingBinary, ldPath, listOf("-hide_banner", "-encoders"), timeoutSec = 15)
        val hasMediaCodec = Regex("""\bh264_mediacodec\b""").containsMatchIn(encodersRes.output)
        val hasLibx264 = Regex("""\blibx264\b""").containsMatchIn(encodersRes.output)
        logBuilder.appendLine("Encoders exit=${encodersRes.exitCode} len=${encodersRes.output.length} h264_mediacodec=$hasMediaCodec libx264=$hasLibx264")

        SelfTestReport(
            completed = true,
            checkedAtMillis = System.currentTimeMillis(),
            ytDlpInitialized = ytOk,
            ytDlpVersion = ytDlpVersion,
            ytDlpError = initErr,
            ffmpegFound = true,
            ffmpegPath = workingBinary.absolutePath,
            ffmpegVersion = firstVersionLine.ifBlank { "FFmpeg ready" },
            hasLibassSubtitles = hasSubtitles,
            hasAssFilter = hasAss,
            hasH264MediaCodec = hasMediaCodec,
            hasLibx264 = hasLibx264,
            ffmpegError = null,
            rawDetails = logBuilder.toString().trim()
        )
    }

    suspend fun updateYtDlp(context: Context): YtDlpUpdateResult = withContext(Dispatchers.IO) {
        val (initOk, initErr) = ensureInitialized(context)
        if (!initOk && initErr?.contains("yt-dlp init") == true) {
            return@withContext YtDlpUpdateResult.Failed(initErr)
        }
        try {
            val status = YoutubeDL.getInstance()
                .updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            val newVersion = try {
                YoutubeDL.getInstance().version(context.applicationContext).orEmpty()
            } catch (_: Exception) {
                ""
            }
            when (status) {
                YoutubeDL.UpdateStatus.DONE -> YtDlpUpdateResult.Updated(
                    "Downloader updated${if (newVersion.isNotBlank()) " to $newVersion" else ""}."
                )
                YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> YtDlpUpdateResult.AlreadyLatest(
                    "Already up to date${if (newVersion.isNotBlank()) " ($newVersion)" else ""}."
                )
                else -> YtDlpUpdateResult.AlreadyLatest("Update check completed.")
            }
        } catch (e: Exception) {
            YtDlpUpdateResult.Failed("Update failed: ${e.message?.take(140) ?: "unknown error"}")
        }
    }

    suspend fun runFfmpeg(
        context: Context,
        args: List<String>,
        processId: String,
        totalDurationSeconds: Double? = null,
        timeoutSeconds: Long = 240L,
        onProgress: (percent: Int, rawLine: String) -> Unit = { _, _ -> }
    ): FfmpegResult = withContext(Dispatchers.IO) {
        val binary = locateFfmpegBinary(context)
            ?: return@withContext FfmpegResult(-1, "FFmpeg binary not found on this device.")

        val command = buildList {
            add(binary.absolutePath)
            addAll(args)
        }

        val outputBuffer = StringBuilder()
        var process: Process? = null
        val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
        val watchdog: java.util.Timer? = null
        var timer: java.util.Timer? = watchdog
        try {
            val pb = ProcessBuilder(command).redirectErrorStream(true)
            val env = pb.environment()
            env["LD_LIBRARY_PATH"] = buildLibraryPath(context, binary)
            env["HOME"] = context.cacheDir.absolutePath
            env["TMPDIR"] = context.cacheDir.absolutePath
            process = pb.start()
            val startedProcess = process
            activeProcesses[processId] = startedProcess

            if (timeoutSeconds > 0L) {
                timer = java.util.Timer("ffmpeg_watchdog_$processId", true).apply {
                    schedule(object : java.util.TimerTask() {
                        override fun run() {
                            timedOut.set(true)
                            try {
                                startedProcess.destroyForcibly()
                            } catch (_: Throwable) {
                                // Ignore
                            }
                        }
                    }, timeoutSeconds * 1000L)
                }
            }

            BufferedReader(InputStreamReader(startedProcess.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val safeLine = line ?: continue
                    if (outputBuffer.length < 32000) {
                        outputBuffer.appendLine(safeLine.take(512))
                    }
                    if (totalDurationSeconds != null && totalDurationSeconds > 0.0) {
                        parseTimeSeconds(safeLine)?.let { secs ->
                            val pct = ((secs / totalDurationSeconds) * 100.0).toInt().coerceIn(0, 100)
                            onProgress(pct, safeLine)
                        }
                    }
                }
            }
            val code = startedProcess.waitFor()
            val wasCancelled = !activeProcesses.containsKey(processId)
            val outText = if (timedOut.get()) {
                "FFmpeg timed out after ${timeoutSeconds}s. ${outputBuffer.toString().take(400)}"
            } else {
                outputBuffer.toString().trim()
            }
            FfmpegResult(if (timedOut.get()) -2 else code, outText, cancelled = wasCancelled && !timedOut.get())
        } catch (t: Throwable) {
            if (t is kotlinx.coroutines.CancellationException) {
                try { process?.destroyForcibly() } catch (_: Throwable) {}
                throw t
            }
            FfmpegResult(-1, t.message ?: "FFmpeg execution failed (${t.javaClass.simpleName}).")
        } finally {
            try { timer?.cancel() } catch (_: Throwable) {}
            activeProcesses.remove(processId)
            try {
                if (process?.isAlive == true) process.destroyForcibly()
            } catch (_: Throwable) {
                // Ignore
            }
        }
    }

    fun cancelFfmpeg(processId: String): Boolean {
        val proc = activeProcesses.remove(processId) ?: return false
        try {
            proc.destroyForcibly()
        } catch (_: Throwable) {
            try { proc.destroy() } catch (_: Throwable) {}
        }
        return true
    }

    /**
     * Executes a binary and drains stdout/stderr concurrently on a daemon thread
     * so large outputs (like `ffmpeg -filters` and `ffmpeg -encoders`) never deadlock.
     */
    private fun execBinary(
        binary: File,
        ldLibraryPath: String,
        args: List<String>,
        timeoutSec: Long,
        maxChars: Int = 80_000
    ): FfmpegResult {
        val command = buildList {
            add(binary.absolutePath)
            addAll(args)
        }
        val output = StringBuilder()
        var process: Process? = null
        return try {
            val pb = ProcessBuilder(command).redirectErrorStream(true)
            val env = pb.environment()
            if (ldLibraryPath.isNotBlank()) env["LD_LIBRARY_PATH"] = ldLibraryPath
            env["HOME"] = binary.parentFile?.absolutePath ?: "/data/local/tmp"
            process = pb.start()

            val readerThread = Thread {
                try {
                    BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                        var line: String?
                        while (reader.readLine().also { line = it } != null) {
                            val safe = line ?: continue
                            synchronized(output) {
                                if (output.length < maxChars) {
                                    output.appendLine(safe)
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Process destroyed or stream closed
                }
            }.apply { isDaemon = true; start() }

            val finished = process.waitFor(timeoutSec, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                readerThread.join(1000)
                FfmpegResult(-1, "Timed out after ${timeoutSec}s. ${synchronized(output) { output.toString().take(400) }}")
            } else {
                readerThread.join(2000)
                FfmpegResult(process.exitValue(), synchronized(output) { output.toString() })
            }
        } catch (e: Exception) {
            process?.destroyForcibly()
            FfmpegResult(-1, e.message ?: "Failed to execute binary.")
        }
    }

    fun parseTimeSeconds(line: String): Double? {
        val matcher = timeRegex.matcher(line)
        if (!matcher.find()) return null
        val hours = matcher.group(1)?.toDoubleOrNull() ?: return null
        val minutes = matcher.group(2)?.toDoubleOrNull() ?: return null
        val seconds = matcher.group(3)?.toDoubleOrNull() ?: return null
        return hours * 3600.0 + minutes * 60.0 + seconds
    }
}
