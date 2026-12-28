package com.example.core.render

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.core.media.AudioProcessor
import com.example.core.media.MediaEngineManager
import com.example.core.media.TranscriptWord
import com.example.data.model.ClipEditOptions
import com.example.data.model.SelfTestReport
import com.example.data.model.VideoEncoderMode
import kotlinx.coroutines.CancellationException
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
    val encoderMode: VideoEncoderMode = VideoEncoderMode.AUTO,
    val editOptions: ClipEditOptions = ClipEditOptions(),
    val languageCode: String = "",
    val coolRenderMode: Boolean = true,
    val thermalGuardEnabled: Boolean = true
)

data class RenderOutcome(
    val outputFile: File,
    val layoutUsed: String,
    val captionsBurned: Boolean,
    val encoderUsed: String,
    val appliedExtras: List<String> = emptyList(),
    val fallbackWarning: String? = null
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

    /**
     * Built-in FFmpeg speech boost filter chain ("Voices louder than the game")
     * using universally supported libavfilter core filters.
     */
    fun voiceBoostFilterForLevel(level: String): String? = when (level.trim().lowercase()) {
        "little" -> "highpass=f=100,equalizer=f=2200:t=q:w=1.2:g=3,acompressor=threshold=-20dB:ratio=2.5:attack=10:release=180:makeup=3dB,alimiter=limit=0.95"
        "lot" -> "highpass=f=130,lowpass=f=8500,equalizer=f=2000:t=q:w=1.0:g=6,acompressor=threshold=-24dB:ratio=4:attack=5:release=140:makeup=6dB,alimiter=limit=0.95"
        else -> null
    }

    suspend fun renderClip(
        context: Context,
        request: RenderRequest,
        selfTest: SelfTestReport,
        onProgress: (percent: Int, message: String) -> Unit
    ): Result<RenderOutcome> = withContext(Dispatchers.IO) {
        try {
            if (!request.sourceVideo.exists()) {
                return@withContext Result.failure(IllegalStateException("Source video file not found for rendering."))
            }
            request.outputDir.mkdirs()
            val fontsDir = CaptionFontManager.ensureFontsInstalled(context)

            val opts = request.editOptions
            val sourceDuration = AudioProcessor.getMediaDurationSeconds(request.sourceVideo)
            val safeMaxDur = if (sourceDuration > 1.0) sourceDuration else Double.MAX_VALUE
            val effStart = (opts.trimStartSeconds ?: request.startSeconds)
                .coerceIn(0.0, if (sourceDuration > 1.5) sourceDuration - 1.0 else 0.0)
            val rawRequestedEnd = (opts.trimEndSeconds ?: request.endSeconds).coerceAtLeast(effStart + 1.0)
            val effEnd = rawRequestedEnd.coerceAtMost(safeMaxDur).coerceAtLeast(effStart + 0.8)
            val rawDuration = (effEnd - effStart).coerceAtLeast(0.8)
            val sourceHasAudio = !opts.removeAudio && hasAudioStream(request.sourceVideo)
            val effAspect = opts.aspectRatio.ifBlank { request.aspectRatio }
            val effPreset = opts.captionPreset.ifBlank { request.captionPreset }
            val effSize = opts.captionSize.ifBlank { request.captionSize }
            val effLayout = opts.layoutMode.ifBlank { request.layoutMode }
            val thermalSnap = ThermalGuard.readSnapshot(context)
            val renderThreads = ThermalGuard.recommendRenderThreads(
                level = if (request.thermalGuardEnabled) thermalSnap.level else ThermalLevel.COOL,
                coolModeEnabled = request.coolRenderMode
            )
            val auto720p = ThermalGuard.shouldForce720p(
                requested720p = request.target720p,
                level = if (request.thermalGuardEnabled) thermalSnap.level else ThermalLevel.COOL,
                availableRamMb = thermalSnap.availableRamMb,
                totalRamMb = thermalSnap.totalRamMb,
                coolModeEnabled = request.coolRenderMode
            )
            val (outW, outH) = outputDimensions(effAspect, auto720p)

            // Preserve ML Kit's detected webcam face box / facetrack center unless the user moved/resized it
            val hasCustomWebcamBox =
                kotlin.math.abs(opts.webcamBoxLeft - 0.68f) > 0.01f ||
                    kotlin.math.abs(opts.webcamBoxTop - 0.02f) > 0.01f ||
                    kotlin.math.abs(opts.webcamBoxWidth - 0.28f) > 0.01f ||
                    kotlin.math.abs(opts.webcamBoxHeight - 0.28f) > 0.01f
            val hasCustomCropX = kotlin.math.abs(opts.frameCropX - 0.5f) > 0.01f

            val baseLayout = if (effLayout == "reframe") {
                val reframeProfile = ReframeProfile.fromId(opts.reframeProfile)
                onProgress(6, "Auto Reframe tracking (${reframeProfile.label})...")
                FaceLayoutAnalyzer.analyzeReframeTrack(
                    sourceFile = request.sourceVideo,
                    startSeconds = effStart,
                    endSeconds = effEnd,
                    profile = reframeProfile,
                    outputAspectRatio = effAspect,
                    coolRenderMode = request.coolRenderMode
                )
            } else {
                onProgress(5, "Analyzing framing (${renderThreads} core(s) cap)...")
                FaceLayoutAnalyzer.analyzeClipLayout(
                    sourceFile = request.sourceVideo,
                    startSeconds = effStart,
                    endSeconds = effEnd,
                    requestedMode = effLayout,
                    outputAspectRatio = effAspect,
                    hasCustomWebcamBox = hasCustomWebcamBox,
                    maxSamples = if (request.coolRenderMode) 4 else 6
                )
            }

            val layoutPlan = when {
                effLayout == "stacked" && hasCustomWebcamBox -> {
                    val wbW = opts.webcamBoxWidth.coerceIn(0.12f, 0.90f)
                    val wbH = opts.webcamBoxHeight.coerceIn(0.12f, 0.90f)
                    val wbL = opts.webcamBoxLeft.coerceIn(0f, (1f - wbW).coerceAtLeast(0f))
                    val wbT = opts.webcamBoxTop.coerceIn(0f, (1f - wbH).coerceAtLeast(0f))
                    baseLayout.copy(
                        layoutMode = "stacked",
                        webcamBoxNorm = NormRect(left = wbL, top = wbT, width = wbW, height = wbH)
                    )
                }
                effLayout == "stacked" -> baseLayout
                effLayout == "reframe" -> baseLayout
                effLayout == "center" || effLayout == "facetrack" -> baseLayout.copy(
                    layoutMode = effLayout,
                    cropCenterXFraction = if (hasCustomCropX) opts.frameCropX.coerceIn(0f, 1f) else baseLayout.cropCenterXFraction
                )
                else -> baseLayout
            }

            // Phase 5 planning: pauses/fillers (only if saving >= 0.5s & capped to 6 segments to keep mobile RAM safe)
            val candidateSegments = if (sourceHasAudio) {
                AutoEditPlanner.buildKeptSegments(
                    words = request.words,
                    clipStartSeconds = effStart,
                    clipDurationSeconds = rawDuration,
                    cutPauses = opts.cutPauses,
                    cutFillers = opts.cutFillers,
                    maxSegments = 6
                )
            } else listOf(TimeWindow(0.0, rawDuration))
            val cutTotalDuration = candidateSegments.sumOf { (it.endSec - it.startSec).coerceAtLeast(0.0) }
            val cutsActive = candidateSegments.size > 1 && (rawDuration - cutTotalDuration) >= 0.5 && cutTotalDuration >= 1.0
            val keptSegments = if (cutsActive) candidateSegments else emptyList()
            val effectiveDuration = if (cutsActive) cutTotalDuration.coerceAtLeast(1.0) else rawDuration

            val autoPunchIns = if (opts.punchIns) {
                AutoEditPlanner.buildPunchInWindowsForWords(
                    words = request.words,
                    clipStartSeconds = effStart,
                    clipDurationSeconds = rawDuration,
                    effectiveDuration = effectiveDuration,
                    keptSegments = if (cutsActive) keptSegments else null
                )
            } else emptyList()
            val manualZoomWindows = opts.customZoomTimes
                .map { t -> t.coerceIn(0.0, (effectiveDuration - 0.6).coerceAtLeast(0.0)) }
                .distinct()
                .sorted()
                .map { start -> TimeWindow(start, (start + 2.2).coerceAtMost(effectiveDuration)) }
            val punchInWindows = (autoPunchIns + manualZoomWindows).sortedBy { it.startSec }

            val needsLoudestScan = sourceHasAudio && (opts.replayOpener || opts.reactionOnBigMoment)
            val loudestMoment = if (needsLoudestScan) {
                onProgress(10, "Finding loudest moment...")
                LoudestMomentDetector.findLoudestMoment(request.sourceVideo, effStart, rawDuration)
            } else null

            // Start each clip with its loudest 2s moment; skip if clip already opens on it
            val useReplayOpener = opts.replayOpener &&
                sourceHasAudio &&
                effectiveDuration > 6.0 &&
                loudestMoment != null &&
                !loudestMoment.alreadyOpensOnIt
            val openerPeakStart = if (useReplayOpener && loudestMoment != null) {
                loudestMoment.offsetSeconds.coerceIn(0.0, (effectiveDuration - 2.2).coerceAtLeast(0.0))
            } else 0.0
            val openerOffsetSec = if (useReplayOpener) 2.0 else 0.0

            val hasEmojiHit = opts.showEmojis && request.words.any { AutoEditPlanner.emojiForWord(it.word) != null }
            val sfxCues = if (opts.addSfx && sourceHasAudio) {
                AutoEditPlanner.buildSfxCues(effectiveDuration, punchInWindows, useReplayOpener, hasEmojiHit)
            } else emptyList()

            // Respect music OFF strictly: no music at all unless level is low/medium/high
            val musicEnabled = opts.musicLevel.lowercase() in setOf("low", "medium", "high")
            val musicFile = if (sourceHasAudio && musicEnabled) {
                opts.musicPath?.let { File(it) }?.takeIf { it.exists() }
                    ?: MediaLibraryManager.listMusicTracks(context).firstOrNull()
            } else null

            // Never use stock B-roll on stream videos (explicit kind or stacked face+game layout)
            val isStream = opts.isStreamContent || layoutPlan.layoutMode == "stacked"
            val effectiveBRollFile = if (!isStream && !opts.bRollPath.isNullOrBlank()) {
                File(opts.bRollPath).takeIf { it.exists() }
            } else null

            // Reaction on the big moment (strictly off when flag is false and no manual reaction image)
            val reactionImageFile = if (opts.reactionOnBigMoment || !opts.reactionImagePath.isNullOrBlank()) {
                opts.reactionImagePath?.let { File(it) }?.takeIf { it.exists() }
            } else null
            val activeReactionEmoji = when {
                !opts.reactionOnBigMoment -> ""
                reactionImageFile != null -> ""
                else -> opts.reactionEmoji.ifBlank { "🔥" }
            }
            val bigMomentStartSec = (loudestMoment?.offsetSeconds ?: (effectiveDuration * 0.45))
                .coerceIn(0.0, (effectiveDuration - 1.5).coerceAtLeast(0.0))
            val reactionDurationSec: Double? = if (opts.reactionOnBigMoment) 2.2 else null

            // Hook line & persistent title strictly honor their ON/OFF switches
            val resolvedHookLine = if (opts.showHookLine) {
                opts.hookLine.ifBlank { request.hookLine.orEmpty() }.ifBlank { request.title.take(60) }
            } else null
            val resolvedPersistentTitle = if (opts.showPersistentTitle) {
                opts.persistentTitle.ifBlank { request.persistentTitle.orEmpty() }.ifBlank { request.title.take(90) }
            } else null

            val voiceBoostFilter = if (sourceHasAudio) voiceBoostFilterForLevel(opts.voiceBoostLevel) else null
            val resolvedCustomText = opts.customTextOverlay.trim().take(100).takeIf { it.isNotBlank() }
            val logoFile = opts.logoPath?.let { File(it) }?.takeIf { it.exists() }

            val appliedExtras = buildList {
                if (opts.removeAudio) add("Muted")
                if (voiceBoostFilter != null) add("Voice boost (${opts.voiceBoostLevel})")
                if (cutsActive) add(if (opts.cutFillers) "Pause/filler cut" else "Pause cut")
                if (punchInWindows.isNotEmpty()) add("Punch-ins")
                if (useReplayOpener) add("Loudest opener")
                if (opts.showEmojis) add("Emoji")
                if (sfxCues.isNotEmpty()) add("SFX")
                if (logoFile != null) add("Logo")
                if (musicFile != null) add("Music (${opts.musicLevel})")
                if (reactionImageFile != null) add("Reaction img")
                if (activeReactionEmoji.isNotBlank()) add("Reaction")
                if (effectiveBRollFile != null) add("B-roll")
                if (resolvedCustomText != null) add("Text")
            }

            val wantsCaptions = (effPreset != "off" && request.words.isNotEmpty()) ||
                !resolvedHookLine.isNullOrBlank() ||
                !resolvedPersistentTitle.isNullOrBlank() ||
                !resolvedCustomText.isNullOrBlank() ||
                activeReactionEmoji.isNotBlank()
            val canBurnAss = selfTest.canUseFfmpegCaptions
            val assFile = if (wantsCaptions) {
                val isAutoPlacement = kotlin.math.abs(opts.captionPlacement - ClipEditOptions.PLACEMENT_AUTO) < 0.02
                val placement = when {
                    isAutoPlacement && layoutPlan.layoutMode == "stacked" -> 0.52
                    isAutoPlacement -> ClipEditOptions.PLACEMENT_BOTTOM
                    else -> opts.captionPlacement
                }
                val assContent = AssCaptionGenerator.generateAss(
                    words = if (effPreset == "off") emptyList() else request.words,
                    clipStartSeconds = effStart,
                    clipDurationSeconds = rawDuration,
                    width = outW,
                    height = outH,
                    presetId = if (effPreset == "off") "bold" else effPreset,
                    sizeId = effSize,
                    placementFraction = placement,
                    activeColorOverride = opts.spokenWordColor.takeIf { it.isNotBlank() },
                    primaryColorOverride = opts.otherWordsColor.takeIf { it.isNotBlank() },
                    fontNameOverride = opts.captionFont.takeIf { it.isNotBlank() },
                    hookLine = resolvedHookLine,
                    persistentTitle = resolvedPersistentTitle,
                    customTextOverlay = resolvedCustomText,
                    emojiEnabled = opts.showEmojis,
                    wordOverrides = opts.wordOverrides,
                    reactionEmoji = activeReactionEmoji,
                    reactionStartSec = bigMomentStartSec,
                    reactionDurationSec = reactionDurationSec,
                    timeOffsetSec = openerOffsetSec,
                    keptSegments = if (cutsActive) keptSegments else null,
                    languageCode = opts.languageCode.ifBlank { request.languageCode }.takeIf { it.isNotBlank() }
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
            var editsFallbackError: String? = null
            val missingLibassWarning = if (assFile != null && !canBurnAss) {
                "Captions skipped: FFmpeg libass/subtitles filter is unavailable."
            } else null

            for (encoder in encodersToTry) {
                val burnAssThisTry = assFile != null && canBurnAss

                // Attempt 1: Full Phase 5 enhanced pipeline (if any extras are active)
                if (appliedExtras.isNotEmpty()) {
                    if (outFile.exists()) outFile.delete()
                    val enhancedArgs = buildEnhancedFfmpegArgs(
                        context = context,
                        sourceFile = request.sourceVideo,
                        outFile = outFile,
                        startSeconds = effStart,
                        rawDuration = rawDuration,
                        effectiveDuration = effectiveDuration,
                        outW = outW,
                        outH = outH,
                        layoutPlan = layoutPlan,
                        assFile = if (burnAssThisTry) assFile else null,
                        fontsDir = fontsDir,
                        encoder = encoder,
                        opts = opts,
                        sourceHasAudio = sourceHasAudio,
                        musicFile = musicFile,
                        logoFile = logoFile,
                        reactionFile = reactionImageFile,
                        bRollFile = effectiveBRollFile,
                        useReplayOpener = useReplayOpener,
                        openerPeakStartSec = openerPeakStart,
                        bigMomentStartSec = bigMomentStartSec,
                        keptSegments = keptSegments,
                        punchInWindows = punchInWindows,
                        sfxCues = sfxCues,
                        renderThreads = renderThreads
                    )
                    val renderTimeoutSec = maxOf(240L, (effectiveDuration * 5.0).toLong()).coerceAtMost(900L)
                    onProgress(15, "Rendering (${renderThreads} core cap • ${appliedExtras.joinToString(", ")})...")
                    val enhRes = MediaEngineManager.runFfmpeg(
                        context = context,
                        args = enhancedArgs,
                        processId = "render_${request.clipId}_enh",
                        totalDurationSeconds = effectiveDuration + openerOffsetSec,
                        timeoutSeconds = renderTimeoutSec
                    ) { pct, _ ->
                        onProgress(15 + (pct * 0.85).toInt(), "Rendering ($pct%)...")
                    }
                    if (enhRes.exitCode == 0 && outFile.exists() && outFile.length() > 10_000L) {
                        return@withContext Result.success(
                            RenderOutcome(
                                outputFile = outFile,
                                layoutUsed = layoutPlan.layoutMode,
                                captionsBurned = burnAssThisTry,
                                encoderUsed = encoder,
                                appliedExtras = appliedExtras,
                                fallbackWarning = missingLibassWarning
                            )
                        )
                    }
                    editsFallbackError = "Enhanced ($encoder) exit ${enhRes.exitCode}: ${compactFfmpegError(enhRes.output)}"
                    lastError = editsFallbackError
                }

                // Attempt 2: Core layout + captions fallback (drops to 720p if 1080p fails)
                if (outFile.exists()) outFile.delete()
                val (safeW, safeH) = if (request.target720p || lastError != "Render failed.") {
                    outputDimensions(effAspect, use720p = true)
                } else outW to outH
                val coreArgs = buildCoreFfmpegArgs(
                    sourceFile = request.sourceVideo,
                    outFile = outFile,
                    startSeconds = effStart,
                    durationSeconds = rawDuration,
                    outW = safeW,
                    outH = safeH,
                    layoutPlan = layoutPlan,
                    assFile = if (burnAssThisTry) assFile else null,
                    fontsDir = fontsDir,
                    encoder = encoder,
                    stripAudio = opts.removeAudio,
                    voiceBoostFilter = voiceBoostFilter,
                    renderThreads = renderThreads
                )
                val coreTimeoutSec = maxOf(240L, (rawDuration * 5.0).toLong()).coerceAtMost(900L)
                onProgress(15, "Rendering clip ($effAspect, ${layoutPlan.layoutMode}, $encoder, ${renderThreads} core cap)...")
                val res = MediaEngineManager.runFfmpeg(
                    context = context,
                    args = coreArgs,
                    processId = "render_${request.clipId}",
                    totalDurationSeconds = rawDuration,
                    timeoutSeconds = coreTimeoutSec
                ) { pct, _ ->
                    onProgress(15 + (pct * 0.85).toInt(), "Rendering ($pct%)...")
                }
                if (res.exitCode == 0 && outFile.exists() && outFile.length() > 10_000L) {
                    val warning = buildString {
                        if (editsFallbackError != null) {
                            append("Warning: fell back without edits (${editsFallbackError}).")
                        }
                        if (missingLibassWarning != null) {
                            if (isNotEmpty()) append(" ")
                            append(missingLibassWarning)
                        }
                    }.ifBlank { null }
                    return@withContext Result.success(
                        RenderOutcome(
                            outputFile = outFile,
                            layoutUsed = layoutPlan.layoutMode,
                            captionsBurned = burnAssThisTry,
                            encoderUsed = encoder,
                            appliedExtras = emptyList(),
                            fallbackWarning = warning
                        )
                    )
                }
                val coreErr = "Core ($encoder) exit ${res.exitCode}: ${compactFfmpegError(res.output)}"
                lastError = coreErr

                // Attempt 3: Plain 720p layout without captions
                if (burnAssThisTry) {
                    if (outFile.exists()) outFile.delete()
                    val (plainW, plainH) = outputDimensions(effAspect, use720p = true)
                    val plainLayout = layoutPlan.copy(layoutMode = if (layoutPlan.layoutMode == "stacked") "center" else layoutPlan.layoutMode)
                    val plainArgs = buildCoreFfmpegArgs(
                        sourceFile = request.sourceVideo,
                        outFile = outFile,
                        startSeconds = effStart,
                        durationSeconds = rawDuration,
                        outW = plainW,
                        outH = plainH,
                        layoutPlan = plainLayout,
                        assFile = null,
                        fontsDir = fontsDir,
                        encoder = encoder,
                        renderThreads = renderThreads
                    )
                    val plainRes = MediaEngineManager.runFfmpeg(
                        context = context,
                        args = plainArgs,
                        processId = "render_${request.clipId}_plain",
                        totalDurationSeconds = rawDuration,
                        timeoutSeconds = 120L
                    ) { pct, _ -> onProgress(15 + (pct * 0.85).toInt(), "Rendering without captions ($pct%)...") }
                    if (plainRes.exitCode == 0 && outFile.exists() && outFile.length() > 10_000L) {
                        val plainWarn = "Warning: rendered WITHOUT captions/edits (fallback). $coreErr"
                        return@withContext Result.success(
                            RenderOutcome(
                                outputFile = outFile,
                                layoutUsed = plainLayout.layoutMode,
                                captionsBurned = false,
                                encoderUsed = encoder,
                                appliedExtras = emptyList(),
                                fallbackWarning = plainWarn
                            )
                        )
                    }
                    lastError = "FFmpeg plain ($encoder) exit ${plainRes.exitCode}: ${compactFfmpegError(plainRes.output)}"
                }
            }
            Result.failure(IllegalStateException(lastError))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(IllegalStateException("Render crashed (${t.javaClass.simpleName}): ${t.message ?: "unknown error"}"))
        }
    }

    private fun hasAudioStream(file: File): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) return true
            }
            false
        } catch (_: Throwable) {
            true // Assume audio present if probe fails so normal path still runs
        } finally {
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    private fun buildEnhancedFfmpegArgs(
        context: Context,
        sourceFile: File,
        outFile: File,
        startSeconds: Double,
        rawDuration: Double,
        effectiveDuration: Double,
        outW: Int,
        outH: Int,
        layoutPlan: FaceLayoutPlan,
        assFile: File?,
        fontsDir: File,
        encoder: String,
        opts: ClipEditOptions,
        sourceHasAudio: Boolean,
        musicFile: File?,
        logoFile: File?,
        reactionFile: File?,
        bRollFile: File?,
        useReplayOpener: Boolean,
        openerPeakStartSec: Double,
        bigMomentStartSec: Double,
        keptSegments: List<TimeWindow>,
        punchInWindows: List<TimeWindow>,
        sfxCues: List<SfxCue>,
        renderThreads: Int = 2
    ): List<String> {
        val inputs = mutableListOf<String>()
        val filters = mutableListOf<String>()

        // Input 0: source video
        inputs.addAll(listOf("-ss", fmt(startSeconds), "-t", fmt(rawDuration), "-i", sourceFile.absolutePath))
        var nextInputIdx = 1

        // Optional logo
        val logoIdx = if (logoFile != null) {
            inputs.addAll(listOf("-i", logoFile.absolutePath))
            nextInputIdx++
        } else -1

        // Optional reaction image
        val reactionIdx = if (reactionFile != null) {
            inputs.addAll(listOf("-i", reactionFile.absolutePath))
            nextInputIdx++
        } else -1

        // Optional B-roll cutaway (already filtered out for stream videos)
        val bRollIdx = if (bRollFile != null) {
            inputs.addAll(listOf("-t", "2.6", "-i", bRollFile.absolutePath))
            nextInputIdx++
        } else -1

        // Optional background music (bounded with -t so FFmpeg never reads past clip end)
        val musicIdx = if (sourceHasAudio && musicFile != null) {
            inputs.addAll(listOf("-stream_loop", "-1", "-t", fmt(effectiveDuration + 2.0), "-i", musicFile.absolutePath))
            nextInputIdx++
        } else -1

        // Optional custom (auto-selected) or synthesized SFX files
        val sfxInputs = if (sourceHasAudio) {
            sfxCues.map { cue ->
                val wav = MediaLibraryManager.resolveSfxFile(context, cue.kind, opts.useCustomSfxAuto)
                inputs.addAll(listOf("-i", wav.absolutePath))
                cue to nextInputIdx++
            }
        } else emptyList()

        // Base video/audio trimming & concat if pause/filler cutting is enabled
        var vLabel = "0:v"
        var aLabel = "0:a"
        if (keptSegments.isNotEmpty() && sourceHasAudio) {
            val vParts = mutableListOf<String>()
            val aParts = mutableListOf<String>()
            keptSegments.forEachIndexed { idx, seg ->
                filters.add("[$vLabel]trim=start=${fmt(seg.startSec)}:end=${fmt(seg.endSec)},setpts=PTS-STARTPTS[vs$idx]")
                filters.add("[$aLabel]atrim=start=${fmt(seg.startSec)}:end=${fmt(seg.endSec)},asetpts=PTS-STARTPTS[as$idx]")
                vParts.add("[vs$idx]")
                aParts.add("[as$idx]")
            }
            val concatInputs = keptSegments.indices.joinToString("") { "${vParts[it]}${aParts[it]}" }
            filters.add("${concatInputs}concat=n=${keptSegments.size}:v=1:a=1[vcut][acut]")
            vLabel = "vcut"
            aLabel = "acut"
        }

        // Base layout crop/scale
        if (layoutPlan.layoutMode == "stacked" && layoutPlan.webcamBoxNorm != null) {
            val topH = (outH * 0.44).roundToInt().let { if (it % 2 == 0) it else it + 1 }
            val botH = outH - topH
            val wb = layoutPlan.webcamBoxNorm
            filters.add("[$vLabel]split=2[vtop][vbot]")
            // Top panel: creator face/webcam cropped close and clearly visible
            filters.add(
                "[vtop]crop=trunc(iw*${fmt(wb.width.toDouble())}/2)*2:trunc(ih*${fmt(wb.height.toDouble())}/2)*2:" +
                    "trunc(iw*${fmt(wb.left.toDouble())}/2)*2:trunc(ih*${fmt(wb.top.toDouble())}/2)*2," +
                    "scale=$outW:$topH:force_original_aspect_ratio=increase,crop=$outW:$topH[cam]"
            )
            // Bottom panel: only the remaining PC/gameplay screen excluding the webcam box
            filters.add("[vbot]${buildGameCropFilter(wb, outW, botH)}")
            filters.add("[cam][game]vstack=inputs=2[vlay]")
        } else {
            val activeTrack = if (layoutPlan.layoutMode == "reframe" && layoutPlan.reframeTrack.size >= 2) {
                if (keptSegments.isNotEmpty()) {
                    AutoReframePlanner.remapTrackForSegments(layoutPlan.reframeTrack, keptSegments)
                } else {
                    layoutPlan.reframeTrack
                }
            } else {
                emptyList()
            }
            val cropFilter = AutoReframePlanner.buildCropFilter(
                outW = outW,
                outH = outH,
                cropCenterXFraction = layoutPlan.cropCenterXFraction,
                reframeTrack = activeTrack
            )
            filters.add("[$vLabel]scale=$outW:$outH:force_original_aspect_ratio=increase,$cropFilter[vlay]")
        }
        vLabel = "vlay"

        // Optional 1.14x punch-ins (centered dynamic zoom on punch windows)
        if (punchInWindows.isNotEmpty()) {
            val enableExpr = punchInWindows.joinToString("+") { "between(t,${fmt(it.startSec)},${fmt(it.endSec)})" }
            val zoomW = (outW / 1.14).roundToInt().let { if (it % 2 == 0) it else it - 1 }
            val zoomH = (outH / 1.14).roundToInt().let { if (it % 2 == 0) it else it - 1 }
            filters.add(
                "[$vLabel]split=2[vp0][vp1];" +
                    "[vp1]crop=$zoomW:$zoomH:(iw-$zoomW)/2:(ih-$zoomH)/2,scale=$outW:$outH[vpz];" +
                    "[vp0][vpz]overlay=0:0:enable='$enableExpr'[vpunch]"
            )
            vLabel = "vpunch"
        }

        // Optional B-roll cutaway around 35% into the clip
        if (bRollIdx >= 0 && effectiveDuration > 5.0) {
            val bStart = (effectiveDuration * 0.35).coerceAtLeast(2.0)
            val bEnd = (bStart + 2.4).coerceAtMost(effectiveDuration - 0.5)
            filters.add("[$bRollIdx:v]scale=$outW:$outH:force_original_aspect_ratio=increase,crop=$outW:$outH,setpts=PTS-STARTPTS+${fmt(bStart)}/TB[vbroll]")
            filters.add("[$vLabel][vbroll]overlay=0:0:enable='between(t,${fmt(bStart)},${fmt(bEnd)})':eof_action=pass[vbr]")
            vLabel = "vbr"
        }

        // Optional logo overlay
        if (logoIdx >= 0) {
            val logoW = (outW * 0.14).roundToInt().coerceAtLeast(64)
            val pad = 32
            val (lx, ly) = when (opts.logoCorner) {
                "top_left" -> "$pad" to "$pad"
                "bottom_left" -> "$pad" to "H-h-$pad"
                "bottom_right" -> "W-w-$pad" to "H-h-$pad"
                else -> "W-w-$pad" to "$pad"
            }
            filters.add("[$logoIdx:v]scale=$logoW:-1[vlogo]")
            filters.add("[$vLabel][vlogo]overlay=$lx:$ly[vlg]")
            vLabel = "vlg"
        }

        // Optional reaction image overlay (timed on big moment when reactionOnBigMoment is ON)
        if (reactionIdx >= 0) {
            val reactW = (outW * 0.18).roundToInt().coerceAtLeast(80)
            filters.add("[$reactionIdx:v]scale=$reactW:-1[vreact]")
            if (opts.reactionOnBigMoment) {
                val rEnd = (bigMomentStartSec + 2.2).coerceAtMost(effectiveDuration)
                filters.add("[$vLabel][vreact]overlay=W-w-36:H-h-220:enable='between(t,${fmt(bigMomentStartSec)},${fmt(rEnd)})'[vrc]")
            } else {
                filters.add("[$vLabel][vreact]overlay=W-w-36:H-h-220[vrc]")
            }
            vLabel = "vrc"
        }

        // Optional loudest-moment opener (prepend 2s teaser from the detected loudest peak; skipped if clip already opens on it)
        if (useReplayOpener) {
            val peakStart = openerPeakStartSec.coerceIn(0.0, (effectiveDuration - 2.2).coerceAtLeast(0.0))
            filters.add("[$vLabel]split=2[vop_src][vmain_src]")
            filters.add("[$aLabel]asplit=2[aop_src][amain_src]")
            filters.add("[vop_src]trim=start=${fmt(peakStart)}:duration=2.0,setpts=PTS-STARTPTS[vop]")
            filters.add("[aop_src]atrim=start=${fmt(peakStart)}:duration=2.0,asetpts=PTS-STARTPTS[aop]")
            filters.add("[vmain_src]setpts=PTS-STARTPTS[vmain2]")
            filters.add("[amain_src]asetpts=PTS-STARTPTS[amain2]")
            filters.add("[vop][aop][vmain2][amain2]concat=n=2:v=1:a=1[vrep][arep]")
            vLabel = "vrep"
            aLabel = "arep"
        }

        // Burn ASS captions last so text is always crisp on top of overlays/B-roll
        if (assFile != null) {
            filters.add("[$vLabel]${CaptionFontManager.buildSubtitlesFilter(assFile, fontsDir)}[vsub]")
            vLabel = "vsub"
        }

        // Audio mixing: normalized to 44.1kHz stereo so amix/sidechaincompress never hang on mismatch
        val finalAudioLabel: String? = if (!sourceHasAudio) {
            null
        } else {
            val mixInputs = mutableListOf<String>()
            val baseNormLabel = "abase_norm"
            val speechFilter = voiceBoostFilterForLevel(opts.voiceBoostLevel)
            val normChain = if (speechFilter != null) {
                "aformat=sample_rates=44100:channel_layouts=stereo,$speechFilter"
            } else {
                "aformat=sample_rates=44100:channel_layouts=stereo"
            }
            filters.add("[$aLabel]$normChain[$baseNormLabel]")
            mixInputs.add("[$baseNormLabel]")

            if (musicIdx >= 0) {
                val levelVol = MediaLibraryManager.musicVolumeForLevel(opts.musicLevel)
                val vol = levelVol.coerceIn(0.05f, 0.50f)
                if (opts.duckMusic) {
                    filters.add("[$baseNormLabel]asplit=2[avoice][asc]")
                    filters.add("[$musicIdx:a]aformat=sample_rates=44100:channel_layouts=stereo,volume=${fmt(vol.toDouble())}[amusraw]")
                    filters.add("[amusraw][asc]sidechaincompress=threshold=0.04:ratio=6:attack=80:release=350[amus]")
                    mixInputs[0] = "[avoice]"
                    mixInputs.add("[amus]")
                } else {
                    filters.add("[$musicIdx:a]aformat=sample_rates=44100:channel_layouts=stereo,volume=${fmt(vol.toDouble())}[amus]")
                    mixInputs.add("[amus]")
                }
            }

            sfxInputs.forEachIndexed { idx, (cue, inputIdx) ->
                val delayMs = (cue.timeSec * 1000.0).roundToInt().coerceAtLeast(0)
                filters.add("[$inputIdx:a]aformat=sample_rates=44100:channel_layouts=stereo,volume=0.45,adelay=$delayMs|$delayMs[sfx$idx]")
                mixInputs.add("[sfx$idx]")
            }

            if (mixInputs.size > 1) {
                filters.add("${mixInputs.joinToString("")}amix=inputs=${mixInputs.size}:duration=first:normalize=0[aout]")
                "[aout]"
            } else {
                "[$baseNormLabel]"
            }
        }

        return buildList {
            add("-y")
            addAll(ThermalGuard.buildThreadArgs(renderThreads))
            addAll(inputs)
            addAll(listOf("-filter_complex", filters.joinToString(";")))
            addAll(listOf("-map", "[$vLabel]"))
            if (finalAudioLabel != null) {
                addAll(listOf("-map", finalAudioLabel, "-c:a", "aac", "-b:a", "128k"))
            } else {
                add("-an")
            }
            addAll(listOf("-c:v", encoder))
            addAll(ThermalGuard.buildEncoderSafetyArgs(encoder, renderThreads))
            addAll(listOf("-movflags", "+faststart"))
            add(outFile.absolutePath)
        }
    }

    private fun buildCoreFfmpegArgs(
        sourceFile: File,
        outFile: File,
        startSeconds: Double,
        durationSeconds: Double,
        outW: Int,
        outH: Int,
        layoutPlan: FaceLayoutPlan,
        assFile: File?,
        fontsDir: File,
        encoder: String,
        stripAudio: Boolean = false,
        voiceBoostFilter: String? = null,
        renderThreads: Int = 2
    ): List<String> {
        val vfChain = mutableListOf<String>()

        if (layoutPlan.layoutMode == "stacked" && layoutPlan.webcamBoxNorm != null) {
            val topH = (outH * 0.44).roundToInt().let { if (it % 2 == 0) it else it + 1 }
            val botH = outH - topH
            val wb = layoutPlan.webcamBoxNorm
            val subSuffix = if (assFile != null) ",${CaptionFontManager.buildSubtitlesFilter(assFile, fontsDir)}" else ""
            val filterComplex =
                "[0:v]split=2[vtop][vbot];" +
                    "[vtop]crop=trunc(iw*${fmt(wb.width.toDouble())}/2)*2:trunc(ih*${fmt(wb.height.toDouble())}/2)*2:" +
                    "trunc(iw*${fmt(wb.left.toDouble())}/2)*2:trunc(ih*${fmt(wb.top.toDouble())}/2)*2," +
                    "scale=$outW:$topH:force_original_aspect_ratio=increase,crop=$outW:$topH[cam];" +
                    "[vbot]${buildGameCropFilter(wb, outW, botH)};" +
                    "[cam][game]vstack=inputs=2$subSuffix[vout]"

            return buildList {
                add("-y")
                addAll(ThermalGuard.buildThreadArgs(renderThreads))
                addAll(listOf("-ss", fmt(startSeconds), "-t", fmt(durationSeconds)))
                addAll(listOf("-i", sourceFile.absolutePath))
                addAll(listOf("-filter_complex", filterComplex, "-map", "[vout]", "-map", "0:a?"))
                addAll(listOf("-c:v", encoder))
                addAll(ThermalGuard.buildEncoderSafetyArgs(encoder, renderThreads))
                addAll(listOf("-c:a", "aac", "-b:a", "128k", "-movflags", "+faststart"))
                add(outFile.absolutePath)
            }
        }

        val coreTrack = if (layoutPlan.layoutMode == "reframe") layoutPlan.reframeTrack else emptyList()
        vfChain.add("scale=$outW:$outH:force_original_aspect_ratio=increase")
        vfChain.add(
            AutoReframePlanner.buildCropFilter(
                outW = outW,
                outH = outH,
                cropCenterXFraction = layoutPlan.cropCenterXFraction,
                reframeTrack = coreTrack
            )
        )
        if (assFile != null) {
            vfChain.add(CaptionFontManager.buildSubtitlesFilter(assFile, fontsDir))
        }

        return buildList {
            add("-y")
            addAll(ThermalGuard.buildThreadArgs(renderThreads))
            addAll(listOf("-ss", fmt(startSeconds), "-t", fmt(durationSeconds)))
            addAll(listOf("-i", sourceFile.absolutePath))
            addAll(listOf("-vf", vfChain.joinToString(",")))
            addAll(listOf("-c:v", encoder))
            addAll(ThermalGuard.buildEncoderSafetyArgs(encoder, renderThreads))
            if (stripAudio) {
                add("-an")
            } else {
                if (!voiceBoostFilter.isNullOrBlank()) {
                    addAll(listOf("-af", voiceBoostFilter))
                }
                addAll(listOf("-c:a", "aac", "-b:a", "128k"))
            }
            addAll(listOf("-movflags", "+faststart"))
            add(outFile.absolutePath)
        }
    }

    /**
     * Picks the largest clean screen rectangle that excludes the creator's webcam box,
     * so the bottom panel in split screen never duplicates the webcam overlay.
     */
    internal fun computeScreenRectExcludingWebcam(wb: NormRect, pad: Float = 0.015f): NormRect {
        val camLeft = wb.left.coerceIn(0f, 1f)
        val camTop = wb.top.coerceIn(0f, 1f)
        val camRight = (wb.left + wb.width).coerceIn(camLeft, 1f)
        val camBottom = (wb.top + wb.height).coerceIn(camTop, 1f)

        val candidates = listOf(
            // Left of webcam (full height)
            NormRect(0f, 0f, (camLeft - pad).coerceAtLeast(0f), 1f),
            // Right of webcam (full height)
            NormRect((camRight + pad).coerceAtMost(1f), 0f, (1f - camRight - pad).coerceAtLeast(0f), 1f),
            // Above webcam (full width)
            NormRect(0f, 0f, 1f, (camTop - pad).coerceAtLeast(0f)),
            // Below webcam (full width)
            NormRect(0f, (camBottom + pad).coerceAtMost(1f), 1f, (1f - camBottom - pad).coerceAtLeast(0f))
        ).filter { it.width >= 0.30f && it.height >= 0.30f }

        val best = candidates.maxByOrNull { it.width * it.height }
        return if (best != null && (best.width * best.height) >= 0.38f) {
            best
        } else {
            NormRect(0f, 0f, 1f, 1f)
        }
    }

    private fun buildGameCropFilter(wb: NormRect, outW: Int, botH: Int): String {
        val gr = computeScreenRectExcludingWebcam(wb)
        val cropPrefix = if (gr.width < 0.99f || gr.height < 0.99f) {
            "crop=trunc(iw*${fmt(gr.width.toDouble())}/2)*2:trunc(ih*${fmt(gr.height.toDouble())}/2)*2:" +
                "trunc(iw*${fmt(gr.left.toDouble())}/2)*2:trunc(ih*${fmt(gr.top.toDouble())}/2)*2,"
        } else ""
        return "${cropPrefix}scale=$outW:$botH:force_original_aspect_ratio=decrease,pad=$outW:$botH:(ow-iw)/2:(oh-ih)/2:black[game]"
    }

    private fun compactFfmpegError(rawOutput: String): String {
        val lines = rawOutput.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        val interesting = lines.filter {
            it.contains("error", ignoreCase = true) ||
                it.contains("invalid", ignoreCase = true) ||
                it.contains("no such", ignoreCase = true) ||
                it.contains("failed", ignoreCase = true) ||
                it.contains("cannot", ignoreCase = true) ||
                it.contains("unknown", ignoreCase = true)
        }
        val chosen = if (interesting.isNotEmpty()) interesting.takeLast(2) else lines.takeLast(2)
        return chosen.joinToString(" | ").ifBlank { rawOutput }.take(220)
    }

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
                try {
                    val out = resolver.openOutputStream(uri)
                        ?: throw IllegalStateException("Could not open MediaStore output stream.")
                    out.use { stream ->
                        FileInputStream(clipFile).use { input -> input.copyTo(stream, 64 * 1024) }
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        values.clear()
                        values.put(MediaStore.Video.Media.IS_PENDING, 0)
                        resolver.update(uri, values, null, null)
                    }
                    Result.success(uri)
                } catch (e: Exception) {
                    runCatching { resolver.delete(uri, null, null) }
                    Result.failure(e)
                }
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
