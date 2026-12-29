package com.example.core.media

import android.content.Context
import android.os.Build
import com.example.data.model.SelfTestReport
import com.yausername.ffmpeg.FFmpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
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

    /**
     * Minimal Termux runtime libraries required by youtubedl-android's bundled libffmpeg.so
     * (and its transitive libs: librubberband, libfontconfig, libx265, libsrt, libglib-2.0)
     * that were previously shipped inside libpython.zip.so before yt-dlp was removed.
     */
    val FFMPEG_RUNTIME_LIBS: List<String> = listOf(
        "libandroid-posix-semaphore.so",
        "libandroid-support.so",
        "libc++_shared.so",
        "libcrypto.so.3",
        "libexpat.so.1"
    )

    internal fun selectBestAbi(
        nativeLibDirName: String,
        supportedAbis: List<String>,
        availableAbis: Set<String>
    ): String? {
        val fromNativeDir = when (nativeLibDirName.lowercase()) {
            "arm64", "arm64-v8a" -> "arm64-v8a"
            "x86_64", "amd64" -> "x86_64"
            else -> null
        }
        if (fromNativeDir != null && fromNativeDir in availableAbis) return fromNativeDir
        return supportedAbis.firstOrNull { it in availableAbis }
            ?: availableAbis.firstOrNull()
    }

    fun ffmpegRuntimeLibDir(context: Context): File =
        File(context.noBackupFilesDir, "youtubedl-android/packages/ffmpeg/usr/lib")

    private fun hasAllRuntimeLibs(dir: File): Boolean =
        FFMPEG_RUNTIME_LIBS.all { name ->
            File(dir, name).let { it.exists() && it.length() > 0L }
        }

    fun ensureFfmpegRuntimeLibs(context: Context): Pair<Int, String?> {
        val appCtx = context.applicationContext
        val availableAbis = try {
            appCtx.assets.list("ffmpeg_deps")?.toSet().orEmpty()
        } catch (_: Exception) {
            emptySet()
        }
        if (availableAbis.isEmpty()) {
            return 0 to "Bundled assets/ffmpeg_deps folder missing."
        }
        val nativeDirName = File(appCtx.applicationInfo.nativeLibraryDir).name
        val abi = selectBestAbi(
            nativeLibDirName = nativeDirName,
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            availableAbis = availableAbis
        ) ?: return 0 to "No matching ABI in assets/ffmpeg_deps (available=${availableAbis.joinToString()})."

        val targetDirs = listOf(
            ffmpegRuntimeLibDir(appCtx),
            File(appCtx.filesDir, "youtubedl-android/packages/ffmpeg/usr/lib")
        )
        val primaryTarget = targetDirs.firstOrNull { dir ->
            try {
                dir.mkdirs()
                dir.exists() && dir.canWrite()
            } catch (_: Exception) {
                false
            }
        } ?: ffmpegRuntimeLibDir(appCtx)

        var copiedCount = 0
        return try {
            primaryTarget.mkdirs()
            for (name in FFMPEG_RUNTIME_LIBS) {
                val assetPath = "ffmpeg_deps/$abi/$name"
                val outFile = File(primaryTarget, name)
                val expectedSize = try {
                    appCtx.assets.openFd(assetPath).use { it.length }
                } catch (_: Exception) {
                    -1L
                }
                if (outFile.exists() && outFile.length() > 0L && (expectedSize <= 0L || outFile.length() == expectedSize)) {
                    continue
                }
                val tmpFile = File(primaryTarget, "$name.tmp")
                appCtx.assets.open(assetPath).use { input ->
                    FileOutputStream(tmpFile).use { output ->
                        input.copyTo(output)
                    }
                }
                tmpFile.setReadable(true, false)
                tmpFile.setExecutable(true, false)
                if (outFile.exists()) outFile.delete()
                if (!tmpFile.renameTo(outFile)) {
                    tmpFile.copyTo(outFile, overwrite = true)
                    tmpFile.delete()
                }
                outFile.setReadable(true, false)
                outFile.setExecutable(true, false)
                copiedCount++
            }
            copiedCount to null
        } catch (e: Exception) {
            copiedCount to "FFmpeg runtime libs copy failed ($abi): ${e.message}"
        }
    }

    suspend fun ensureInitialized(context: Context): Pair<Boolean, String?> =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val libDir = ffmpegRuntimeLibDir(appCtx)
            if (initialized && hasAllRuntimeLibs(libDir)) {
                return@withContext true to null
            }
            var ffErr: String? = null
            if (!initialized) {
                try {
                    FFmpeg.getInstance().init(appCtx)
                } catch (e: Exception) {
                    ffErr = "FFmpeg init: ${e.message}"
                }
            }
            val (_, depsErr) = ensureFfmpegRuntimeLibs(appCtx)
            val combinedErr = listOfNotNull(ffErr, depsErr).joinToString(" | ").ifBlank { null }
            val ok = ffErr == null && depsErr == null
            if (ok) initialized = true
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

        val (_, initErr) = ensureInitialized(appCtx)
        val ytDlpVersion = "Removed (local video mode)"
        val ytOk = false
        logBuilder.appendLine("yt-dlp removed to reduce app size; local video + bundled FFmpeg active.")
        val runtimeLibDir = ffmpegRuntimeLibDir(appCtx)
        val presentDeps = FFMPEG_RUNTIME_LIBS.filter { File(runtimeLibDir, it).let { f -> f.exists() && f.length() > 0L } }
        logBuilder.appendLine("FFmpeg runtime libs (${presentDeps.size}/${FFMPEG_RUNTIME_LIBS.size}): ${presentDeps.joinToString(", ")}")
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

        // Real 1-frame caption font burn test using filesDir/fonts + fonts.conf
        val fontsDir = com.example.core.render.CaptionFontManager.ensureFontsInstalled(appCtx)
        val fontsConf = com.example.core.render.CaptionFontManager.fontsConfFile(appCtx)
        val installedFonts = com.example.core.render.CaptionFontManager.listInstalledFonts(appCtx)
        val (fontTestPassed, fontTestDetail) = if (!hasSubtitles && !hasAss) {
            false to "Skipped — FFmpeg subtitles/ass filter not available."
        } else if (installedFonts.isEmpty()) {
            false to "No .ttf/.otf font files found in ${fontsDir.absolutePath}."
        } else {
            runCaptionFontBurnTest(
                appCtx = appCtx,
                binary = workingBinary,
                ldPath = ldPath,
                fontsDir = fontsDir,
                fontsConf = fontsConf,
                installedCount = installedFonts.size,
                logBuilder = logBuilder
            )
        }
        logBuilder.appendLine("CAPTION_FONT_TEST=${if (fontTestPassed) "PASS" else "FAIL"}|$fontTestDetail")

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
            rawDetails = logBuilder.toString().trim(),
            captionFontCheckDone = true,
            captionFontFound = fontTestPassed,
            captionFontDetail = fontTestDetail
        )
    }

    private fun runCaptionFontBurnTest(
        appCtx: Context,
        binary: File,
        ldPath: String,
        fontsDir: File,
        fontsConf: File,
        installedCount: Int,
        logBuilder: StringBuilder
    ): Pair<Boolean, String> {
        val testFontName = "Montserrat Black"
        val tmpAss = File(appCtx.cacheDir, "selftest_font.ass")
        val tmpPng = File(appCtx.cacheDir, "selftest_font.png")
        return try {
            val assContent = """
                [Script Info]
                ScriptType: v4.00+
                PlayResX: 640
                PlayResY: 360

                [V4+ Styles]
                Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding
                Style: Default,$testFontName,48,&H00FFFFFF,&H0000FFFF,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,1,3,1,5,20,20,20,1

                [Events]
                Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text
                Dialogue: 0,0:00:00.00,0:00:01.00,Default,,0,0,0,,FONT TEST
            """.trimIndent()
            tmpAss.writeText(assContent, Charsets.UTF_8)
            if (tmpPng.exists()) tmpPng.delete()

            val subFilter = com.example.core.render.CaptionFontManager.buildSubtitlesFilter(tmpAss, fontsDir)
            val env = mapOf(
                "FONTCONFIG_FILE" to fontsConf.absolutePath,
                "FONTCONFIG_PATH" to appCtx.filesDir.absolutePath,
                "HOME" to appCtx.cacheDir.absolutePath,
                "TMPDIR" to appCtx.cacheDir.absolutePath
            )
            val res = execBinary(
                binary = binary,
                ldLibraryPath = ldPath,
                args = listOf(
                    "-y", "-hide_banner", "-v", "verbose",
                    "-f", "lavfi", "-i", "color=c=black:s=640x360:d=0.2:r=5",
                    "-vf", subFilter,
                    "-frames:v", "1",
                    tmpPng.absolutePath
                ),
                timeoutSec = 15,
                maxChars = 40_000,
                extraEnv = env
            )
            val fontSelectLine = res.output.lineSequence()
                .firstOrNull { it.contains("fontselect:", ignoreCase = true) }
                ?.trim()
                .orEmpty()
            val libassLines = res.output.lineSequence()
                .filter {
                    it.contains("Parsed_subtitles", ignoreCase = true) ||
                        it.contains("fontselect:", ignoreCase = true) ||
                        it.contains("libass", ignoreCase = true) ||
                        it.contains("font", ignoreCase = true)
                }
                .take(8)
                .joinToString("\n")
            if (libassLines.isNotBlank()) {
                logBuilder.appendLine("Caption burn log:\n$libassLines")
            }

            val frameOk = res.exitCode == 0 && tmpPng.exists() && tmpPng.length() > 100L
            if (!frameOk) {
                val errSnippet = res.output.lineSequence()
                    .filter { it.isNotBlank() }
                    .toList()
                    .takeLast(3)
                    .joinToString(" | ")
                    .take(180)
                return false to "Test burn failed (exit ${res.exitCode}): $errSnippet"
            }

            val matchedBundledFont = fontSelectLine.contains("montserrat", ignoreCase = true) ||
                fontSelectLine.contains(fontsDir.absolutePath, ignoreCase = true)
            val missingFontWarning = res.output.contains("could not find font", ignoreCase = true) ||
                res.output.contains("no fonts", ignoreCase = true) ||
                res.output.contains("Glyph 0x", ignoreCase = true)

            when {
                matchedBundledFont -> true to "Found '$testFontName' ($installedCount fonts in filesDir/fonts). ${fontSelectLine.take(120)}"
                fontSelectLine.isNotBlank() && !missingFontWarning ->
                    false to "Fallback font used instead of '$testFontName' ($installedCount bundled): ${fontSelectLine.take(140)}"
                missingFontWarning ->
                    false to "Font '$testFontName' not found by libass ($installedCount files in filesDir/fonts)."
                else ->
                    true to "Test frame burned OK with fontsdir ($installedCount fonts installed). libass did not log fontselect line."
            }
        } catch (t: Throwable) {
            false to "Caption font test error: ${t.message ?: t.javaClass.simpleName}"
        } finally {
            try { tmpAss.delete() } catch (_: Throwable) {}
            try { tmpPng.delete() } catch (_: Throwable) {}
        }
    }

    suspend fun updateYtDlp(context: Context): YtDlpUpdateResult =
        YtDlpUpdateResult.AlreadyLatest("yt-dlp is removed in this lightweight local-video build.")

    suspend fun runFfmpeg(
        context: Context,
        args: List<String>,
        processId: String,
        totalDurationSeconds: Double? = null,
        timeoutSeconds: Long = 240L,
        onProgress: (percent: Int, rawLine: String) -> Unit = { _, _ -> }
    ): FfmpegResult = withContext(Dispatchers.IO) {
        ensureInitialized(context)
        val binary = locateFfmpegBinary(context)
            ?: return@withContext FfmpegResult(-1, "FFmpeg binary not found on this device.")

        val command = buildList {
            add(binary.absolutePath)
            if ("-nostdin" !in args) add("-nostdin")
            addAll(args)
        }

        val outputBuffer = StringBuilder()
        var process: Process? = null
        val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
        val stalled = java.util.concurrent.atomic.AtomicBoolean(false)
        val lastOutputMs = java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis())
        val startedAtMs = lastOutputMs.get()
        val stallLimitMs = 75_000L
        var timer: java.util.Timer? = null
        try {
            com.example.core.render.CaptionFontManager.ensureFontsInstalled(context)
            val fontsConf = com.example.core.render.CaptionFontManager.fontsConfFile(context)
            val pb = ProcessBuilder(command).redirectErrorStream(true)
            val env = pb.environment()
            env["LD_LIBRARY_PATH"] = buildLibraryPath(context, binary)
            env["HOME"] = context.cacheDir.absolutePath
            env["TMPDIR"] = context.cacheDir.absolutePath
            env["FONTCONFIG_FILE"] = fontsConf.absolutePath
            env["FONTCONFIG_PATH"] = context.filesDir.absolutePath
            process = pb.start()
            val startedProcess = process
            activeProcesses[processId] = startedProcess

            val totalLimitMs = if (timeoutSeconds > 0L) timeoutSeconds * 1000L else Long.MAX_VALUE
            timer = java.util.Timer("ffmpeg_watchdog_$processId", true).apply {
                scheduleAtFixedRate(object : java.util.TimerTask() {
                    override fun run() {
                        val now = System.currentTimeMillis()
                        val elapsed = now - startedAtMs
                        val idle = now - lastOutputMs.get()
                        if (elapsed >= totalLimitMs) {
                            timedOut.set(true)
                            try {
                                startedProcess.destroyForcibly()
                            } catch (_: Throwable) {
                                // Ignore
                            }
                            cancel()
                        } else if (idle >= stallLimitMs) {
                            stalled.set(true)
                            try {
                                startedProcess.destroyForcibly()
                            } catch (_: Throwable) {
                                // Ignore
                            }
                            cancel()
                        }
                    }
                }, 5_000L, 5_000L)
            }

            BufferedReader(InputStreamReader(startedProcess.inputStream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    lastOutputMs.set(System.currentTimeMillis())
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
            val aborted = timedOut.get() || stalled.get()
            val outText = when {
                stalled.get() -> "FFmpeg stalled with no progress for ${stallLimitMs / 1000}s. ${outputBuffer.toString().take(400)}"
                timedOut.get() -> "FFmpeg timed out after ${timeoutSeconds}s. ${outputBuffer.toString().take(400)}"
                else -> outputBuffer.toString().trim()
            }
            val finalCode = when {
                stalled.get() -> -3
                timedOut.get() -> -2
                else -> code
            }
            FfmpegResult(finalCode, outText, cancelled = wasCancelled && !aborted)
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
        maxChars: Int = 80_000,
        extraEnv: Map<String, String> = emptyMap()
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
            extraEnv.forEach { (k, v) -> env[k] = v }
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
