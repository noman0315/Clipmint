package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ClipMintApp
import com.example.core.media.AppStorage
import com.example.core.media.MediaEngineManager
import com.example.core.media.Phase2PipelineRunner
import com.example.core.media.SampleVideoDownloader
import com.example.core.media.SourceDownloader
import com.example.core.media.WhisperTestResult
import com.example.core.media.WhisperTranscriber
import com.example.core.media.YtDlpUpdateResult
import com.example.core.network.ApiKeyTester
import com.example.core.network.LlmClient
import com.example.core.ranking.ClipMintPrompts
import com.example.core.ranking.HighlightRanker
import com.example.core.ranking.ParsedPromptOptions
import com.example.core.ranking.PromptParser
import com.example.core.render.BatchZipExporter
import com.example.core.render.BatchZipResult
import com.example.core.render.ClipRenderer
import com.example.core.render.RenderRequest
import com.example.core.render.ThermalGuard
import com.example.core.render.ThermalSnapshot
import com.example.data.local.ClipEntity
import com.example.data.local.ClipRunEntity
import com.example.data.local.SavedPromptEntity
import com.example.data.model.AiProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AppSettings
import com.example.data.model.ChannelVideoItem
import com.example.data.model.KeyTestResult
import com.example.data.model.PipelineProgressUi
import com.example.data.model.SelfTestReport
import com.example.data.model.SpokenLanguage
import com.example.data.model.ThemeMode
import com.example.data.model.TranscriptJsonCodec
import com.example.data.model.TranscriptionEngine
import com.example.data.model.VideoEncoderMode
import com.example.data.model.VideoQuality
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ClipMintApp
    private val settingsRepo = app.settingsRepository
    private val db = app.database

    val settings: StateFlow<AppSettings> = settingsRepo.settingsFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppSettings()
        )

    private val _selfTestRunning = MutableStateFlow(false)
    val selfTestRunning: StateFlow<Boolean> = _selfTestRunning.asStateFlow()

    val selfTestReport: StateFlow<SelfTestReport> = settingsRepo.selfTestReportFlow
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = SelfTestReport()
        )

    val runs: StateFlow<List<ClipRunEntity>> = db.clipRunDao().observeAllRuns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clips: StateFlow<List<ClipEntity>> = db.clipDao().observeAllClips()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val channelProfiles: StateFlow<List<com.example.data.local.ChannelProfileEntity>> =
        db.channelProfileDao().observeProfiles()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _keyTestResults = MutableStateFlow<Map<AiProvider, KeyTestResult>>(emptyMap())
    val keyTestResults: StateFlow<Map<AiProvider, KeyTestResult>> = _keyTestResults.asStateFlow()

    private val _ytDlpUpdateStatus = MutableStateFlow<String?>(null)
    val ytDlpUpdateStatus: StateFlow<String?> = _ytDlpUpdateStatus.asStateFlow()

    private val _ytDlpUpdating = MutableStateFlow(false)
    val ytDlpUpdating: StateFlow<Boolean> = _ytDlpUpdating.asStateFlow()

    private val _whisperTestResult = MutableStateFlow<WhisperTestResult?>(null)
    val whisperTestResult: StateFlow<WhisperTestResult?> = _whisperTestResult.asStateFlow()

    // Phase 2 state
    private val _sharedUrl = MutableStateFlow<String?>(null)
    val sharedUrl: StateFlow<String?> = _sharedUrl.asStateFlow()

    private val _channelVideos = MutableStateFlow<List<ChannelVideoItem>>(emptyList())
    val channelVideos: StateFlow<List<ChannelVideoItem>> = _channelVideos.asStateFlow()

    private val _channelLoading = MutableStateFlow(false)
    val channelLoading: StateFlow<Boolean> = _channelLoading.asStateFlow()

    private val _channelError = MutableStateFlow<String?>(null)
    val channelError: StateFlow<String?> = _channelError.asStateFlow()

    private val _cookiesImported = MutableStateFlow(false)
    val cookiesImported: StateFlow<Boolean> = _cookiesImported.asStateFlow()

    private val _thermalSnapshot = MutableStateFlow(ThermalGuard.readSnapshot(application))
    val thermalSnapshot: StateFlow<ThermalSnapshot> = _thermalSnapshot.asStateFlow()

    fun refreshThermalSnapshot() {
        _thermalSnapshot.value = ThermalGuard.readSnapshot(getApplication())
    }

    private val _pipelineState = MutableStateFlow(PipelineProgressUi())
    val pipelineState: StateFlow<PipelineProgressUi> = _pipelineState.asStateFlow()

    private var pipelineJob: Job? = null
    @Volatile
    private var pipelineStopped = false

    fun onSharedTextReceived(text: String?) {
        if (text.isNullOrBlank()) return
        val urlMatch = Regex("""https?://\S+""").find(text)?.value
        if (urlMatch != null) {
            _sharedUrl.value = urlMatch.trim()
        }
    }

    fun consumeSharedUrl() {
        _sharedUrl.value = null
    }

    fun fetchChannelVideos(url: String) {
        viewModelScope.launch {
            _channelLoading.value = true
            _channelError.value = null
            _channelVideos.value = emptyList()
            val result = SourceDownloader.fetchChannelVideos(getApplication(), url)
            result.onSuccess { _channelVideos.value = it }
                .onFailure { _channelError.value = it.message ?: "Failed to load channel." }
            _channelLoading.value = false
        }
    }

    fun clearChannelVideos() {
        _channelVideos.value = emptyList()
        _channelError.value = null
    }

    fun importCookies(uri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val res = SourceDownloader.importCookiesFromUri(getApplication(), uri)
            res.onSuccess {
                _cookiesImported.value = true
                onResult("cookies.txt imported locally.")
            }.onFailure {
                onResult(it.message ?: "Failed to import cookies.txt.")
            }
        }
    }

    fun saveYouTubeCookiesFromWebView(onResult: (Result<String>) -> Unit) {
        viewModelScope.launch {
            val res = SourceDownloader.exportWebViewCookies(getApplication())
            res.onSuccess {
                _cookiesImported.value = true
                onResult(Result.success("YouTube cookies saved locally."))
            }.onFailure {
                onResult(Result.failure(it))
            }
        }
    }

    fun isMeteredNetwork(): Boolean = Phase2PipelineRunner.isMeteredNetwork(getApplication())

    fun startPhase2Run(
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage,
        existingRunId: Long? = null,
        customSrtUri: String? = null
    ) {
        if (pipelineJob?.isActive == true) return
        pipelineStopped = false
        pipelineJob = viewModelScope.launch {
            val runId = existingRunId ?: app.database.clipRunDao().upsertRun(
                ClipRunEntity(
                    title = if (isLocalUri) "Local video" else "YouTube video",
                    sourceUri = sourceInput,
                    sourceIsUrl = !isLocalUri,
                    status = "queued",
                    progressPercent = 0,
                    stageMessage = "Queued",
                    profileId = settings.value.activeProfileId
                )
            )
            Phase2PipelineRunner.run(
                context = getApplication(),
                runDao = app.database.clipRunDao(),
                runId = runId,
                sourceInput = sourceInput,
                isLocalUri = isLocalUri,
                quality = quality,
                language = language,
                settings = settings.value,
                isStopped = { pipelineStopped },
                customSrtUri = customSrtUri,
                onUiUpdate = { ui -> _pipelineState.value = ui }
            )
        }
    }

    /**
     * One-click end-to-end "Generate Shorts" pipeline:
     * Fetch/import -> Extract audio -> Transcribe -> Rank highlights -> Auto-render clips.
     */
    fun generateShortsEndToEnd(
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage,
        promptText: String,
        explicitKind: String?,
        aspectRatio: String,
        defaultClipCount: Int?,
        defaultEditOptions: com.example.data.model.ClipEditOptions? = null,
        customSrtUri: String? = null,
        onComplete: (Int) -> Unit = {}
    ) {
        if (pipelineJob?.isActive == true) return
        pipelineStopped = false
        pipelineJob = viewModelScope.launch {
            val appCtx = getApplication<android.app.Application>()
            try {
                _rankingStatus.value = if (!customSrtUri.isNullOrBlank()) {
                    "Step 1/3: Fetching video & reading .SRT..."
                } else {
                    "Step 1/4: Fetching & transcribing..."
                }
                val runId = app.database.clipRunDao().upsertRun(
                    ClipRunEntity(
                        title = if (isLocalUri) "Local video" else "YouTube video",
                        sourceUri = sourceInput,
                        sourceIsUrl = !isLocalUri,
                        status = "queued",
                        progressPercent = 0,
                        stageMessage = "Starting Generate Shorts...",
                        profileId = settings.value.activeProfileId
                    )
                )
                Phase2PipelineRunner.run(
                    context = appCtx,
                    runDao = app.database.clipRunDao(),
                    runId = runId,
                    sourceInput = sourceInput,
                    isLocalUri = isLocalUri,
                    quality = quality,
                    language = language,
                    settings = settings.value,
                    isStopped = { pipelineStopped },
                    customSrtUri = customSrtUri,
                    keepForegroundAlive = true,
                    onUiUpdate = { ui -> _pipelineState.value = ui }
                )

                val doneUi = _pipelineState.value
                if (pipelineStopped || doneUi.stage != "done" || doneUi.transcriptPath == null) {
                    _rankingStatus.value = doneUi.errorMessage ?: "Pipeline stopped before ranking."
                    return@launch
                }

                // Re-start foreground service with WakeLock for Steps 3 & 4 so Android won't kill the app during heavy FFmpeg renders
                com.example.core.media.PipelineForegroundService.start(
                    appCtx,
                    "ClipMint • Ranking & Rendering",
                    "Analyzing scenes & ranking highlights..."
                )

                // Step 2: Rank highlights (prompt number always wins over chip; null = auto ~1 clip per 4 min)
                _rankingInProgress.value = true
                val parsedBase = PromptParser.parseLocal(promptText, defaultClipCount ?: 5)
                val effectiveCount = parsedBase.numClips ?: defaultClipCount
                val effectiveAspectRatio = if (aspectRatio == "auto" || aspectRatio.isBlank()) {
                    parsedBase.aspectRatio ?: "9:16"
                } else {
                    aspectRatio
                }
                val parsedLocal = parsedBase.copy(
                    numClips = effectiveCount,
                    aspectRatio = effectiveAspectRatio
                )
                val countDesc = parsedLocal.numClips?.toString() ?: "auto"
                _rankingStatus.value = "Step 3/4: Ranking $countDesc highlight(s)..."
                val transcriptFile = File(doneUi.transcriptPath)
                val transcript = try {
                    TranscriptJsonCodec.fromJson(transcriptFile.readText())
                } catch (t: Throwable) {
                    _rankingStatus.value = "Failed to read transcript: ${t.message}"
                    _rankingInProgress.value = false
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", "Could not read transcript.")
                    return@launch
                }
                val runDir = Phase2PipelineRunner.getRunDir(appCtx, runId)
                val sourceFile = runDir.listFiles()?.firstOrNull {
                    it.isFile && it.name.startsWith("source.") &&
                        it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
                }
                val rankRes = HighlightRanker.rankTranscript(
                    settings = settings.value,
                    runDir = runDir,
                    runId = runId,
                    videoTitle = doneUi.title.ifBlank { "Video" },
                    transcript = transcript,
                    userPrompt = promptText,
                    parsedOptions = parsedLocal,
                    explicitKind = explicitKind,
                    context = appCtx,
                    sourceVideoFile = sourceFile,
                    onProgress = { msg ->
                        _rankingStatus.value = msg
                        com.example.core.media.PipelineForegroundService.update(appCtx, "ClipMint • Ranking", msg, 10)
                    }
                )
                val ranked = rankRes.getOrElse { err ->
                    _rankingStatus.value = err.message ?: "Ranking failed."
                    _rankingInProgress.value = false
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ranking failed", err.message ?: "Error")
                    return@launch
                }

                val savedEntities = HighlightRanker.toClipEntities(runId, ranked).map { entity ->
                    val id = app.database.clipDao().upsertClip(entity)
                    entity.copy(id = id)
                }
                _rankingInProgress.value = false

                // Step 3: Auto-render ALL ranked clips with safe per-clip isolation & MediaCodec cooldown
                var renderedCount = 0
                var lastRenderErr: String? = null
                if (sourceFile != null) {
                    val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
                    val activeProfile = channelProfiles.value.firstOrNull { it.id == settings.value.activeProfileId }
                    val defaultPreset = activeProfile?.defaultCaptionPreset ?: "bold"
                    val defaultCorner = activeProfile?.logoCorner ?: "top_right"

                    for ((idx, clip) in savedEntities.withIndex()) {
                        if (pipelineStopped) break
                        val (safeToRender, snap) = ThermalGuard.waitForSafeRenderWindow(
                            context = appCtx,
                            enabled = settings.value.thermalGuardEnabled,
                            coolModeEnabled = settings.value.coolRenderMode,
                            isStopped = { pipelineStopped },
                            onSnapshot = { _thermalSnapshot.value = it },
                            onWaitingMessage = { msg ->
                                _rankingStatus.value = msg
                                _renderMessage.value = msg
                                com.example.core.media.PipelineForegroundService.update(
                                    appCtx,
                                    "ClipMint • Thermal Guard",
                                    msg,
                                    ((idx.toDouble() / savedEntities.size.coerceAtLeast(1)) * 100).toInt()
                                )
                            }
                        )
                        if (!safeToRender) {
                            lastRenderErr = "Paused safely by Thermal Guard (${snap.summary}). Tap 'Render pending' in Your Clips when your phone cools down."
                            _renderMessage.value = lastRenderErr
                            break
                        }
                        _renderingClipId.value = clip.id
                        val stepMsg = "Step 4/4: Rendering clip ${idx + 1}/${savedEntities.size} ($aspectRatio • ${snap.tempLabel})..."
                        _rankingStatus.value = stepMsg
                        com.example.core.media.PipelineForegroundService.update(
                            appCtx,
                            "ClipMint • Rendering (${idx + 1}/${savedEntities.size})",
                            "${clip.title} • ${snap.level.label}",
                            ((idx.toDouble() / savedEntities.size.coerceAtLeast(1)) * 100).toInt()
                        )

                        val baseDefaults = defaultEditOptions ?: com.example.data.local.EditDefaultsStore.load(appCtx)
                            .toClipEditOptions(
                                aspectRatio = aspectRatio,
                                isStreamContent = explicitKind.equals("stream", ignoreCase = true),
                                hasStockKeys = settings.value.pexelsKey.isNotBlank() || settings.value.pixabayKey.isNotBlank(),
                                resolvedLogoPath = com.example.core.render.MediaLibraryManager.listLogos(appCtx).firstOrNull()?.absolutePath
                            )
                        val isStream = explicitKind.equals("stream", ignoreCase = true) ||
                            baseDefaults.isStreamContent ||
                            baseDefaults.layoutMode == "stacked"
                        var opts = baseDefaults.copy(
                            aspectRatio = aspectRatio,
                            logoCorner = baseDefaults.logoCorner.ifBlank { defaultCorner },
                            isStreamContent = isStream,
                            bRollPath = if (isStream) null else baseDefaults.bRollPath,
                            languageCode = language.code
                        )

                        // Auto-fetch real stock B-roll only when ON, not a stream video, and a Pexels/Pixabay key exists
                        if (opts.autoBRoll && !isStream && opts.bRollPath.isNullOrBlank() &&
                            (settings.value.pexelsKey.isNotBlank() || settings.value.pixabayKey.isNotBlank())
                        ) {
                            val bQuery = opts.bRollQuery.ifBlank {
                                com.example.core.render.AutoEditPlanner.deriveBRollQuery(clip.title)
                            }
                            _renderMessage.value = "Clip ${idx + 1}/${savedEntities.size}: Fetching stock B-roll ($bQuery)..."
                            val bRes = com.example.core.render.BRollFetcher.fetchBRoll(
                                query = bQuery,
                                destDir = com.example.core.render.MediaLibraryManager.brollDir(appCtx),
                                pexelsKey = settings.value.pexelsKey,
                                pixabayKey = settings.value.pixabayKey
                            )
                            bRes.onSuccess { fetched ->
                                opts = opts.copy(bRollQuery = bQuery, bRollPath = fetched.file.absolutePath)
                            }
                        }
                        com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, clip.id, opts)

                        // Slice words to this clip only to avoid passing thousands of words into FFmpeg/ASS
                        val clipWords = transcript.words.filter { w ->
                            w.end >= (clip.startSeconds - 1.0) && w.start <= (clip.endSeconds + 1.0)
                        }

                        val renderRes = ClipRenderer.renderClip(
                            context = appCtx,
                            request = RenderRequest(
                                clipId = clip.id,
                                rank = clip.rank,
                                title = clip.title,
                                sourceVideo = sourceFile,
                                outputDir = clipsOutDir,
                                startSeconds = clip.startSeconds,
                                endSeconds = clip.endSeconds,
                                aspectRatio = opts.aspectRatio,
                                captionPreset = opts.captionPreset,
                                captionSize = opts.captionSize,
                                captionPlacement = opts.captionPlacement,
                                words = clipWords,
                                layoutMode = if (opts.layoutMode == "auto") clip.layout else opts.layoutMode,
                                encoderMode = settings.value.videoEncoder,
                                editOptions = opts,
                                languageCode = opts.languageCode,
                                coolRenderMode = settings.value.coolRenderMode,
                                thermalGuardEnabled = settings.value.thermalGuardEnabled
                            ),
                            selfTest = selfTestReport.value
                        ) { pct, msg ->
                            _renderMessage.value = "Clip ${idx + 1}/${savedEntities.size}: $msg ($pct%)"
                        }
                        renderRes.onSuccess { outcome ->
                            app.database.clipDao().upsertClip(
                                clip.copy(
                                    filePath = outcome.outputFile.absolutePath,
                                    layout = outcome.layoutUsed
                                )
                            )
                            renderedCount++
                            outcome.fallbackWarning?.let { warn ->
                                lastRenderErr = "Clip #${clip.rank}: $warn"
                                _renderMessage.value = lastRenderErr
                            }
                        }.onFailure { err ->
                            lastRenderErr = "Clip #${clip.rank}: ${err.message}"
                            _renderMessage.value = lastRenderErr
                        }

                        // Let hardware MediaCodec buffers, native RAM, and heat dissipate between clips
                        val afterSnap = ThermalGuard.readSnapshot(appCtx)
                        _thermalSnapshot.value = afterSnap
                        if (idx < savedEntities.lastIndex) {
                            val coolMs = ThermalGuard.recommendedCooldownMs(afterSnap.level, settings.value.coolRenderMode)
                            _renderMessage.value = "Cooling down (${coolMs / 1000}s • ${afterSnap.summary})..."
                            System.gc()
                            kotlinx.coroutines.delay(coolMs)
                        }
                    }
                    _renderingClipId.value = null
                }

                val summary = when {
                    lastRenderErr != null && renderedCount < savedEntities.size ->
                        "Done: $renderedCount/${savedEntities.size} rendered (tap 'Render pending' in Your Clips to retry). $lastRenderErr"
                    lastRenderErr != null ->
                        "Done: $renderedCount/${savedEntities.size} rendered with warning. $lastRenderErr"
                    else ->
                        "Done! $renderedCount/${savedEntities.size} Short(s) ready in Your Clips."
                }
                _rankingStatus.value = summary
                _renderMessage.value = summary
                com.example.core.media.PipelineForegroundService.finish(
                    appCtx,
                    "ClipMint ready",
                    "$renderedCount/${savedEntities.size} Short(s) rendered."
                )
                onComplete(renderedCount)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                _renderingClipId.value = null
                _rankingInProgress.value = false
                com.example.core.media.PipelineForegroundService.stop(appCtx)
                throw ce
            } catch (t: Throwable) {
                _renderingClipId.value = null
                _rankingInProgress.value = false
                val msg = "Unexpected error (${t.javaClass.simpleName}): ${t.message ?: "unknown"}"
                _rankingStatus.value = msg
                _renderMessage.value = msg
                com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
            }
        }
    }

    /**
     * Captions-only pipeline: downloads/imports source, extracts audio & transcribes (or uses
     * attached .SRT/.VTT without Whisper), skips HighlightRanker and all cutting/extras, and
     * burns captions onto the entire video as a single clip in Your Clips.
     */
    fun burnCaptionsOnlyEndToEnd(
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage,
        aspectRatio: String,
        defaultEditOptions: com.example.data.model.ClipEditOptions? = null,
        customSrtUri: String? = null,
        onComplete: () -> Unit = {}
    ) {
        if (_rankingInProgress.value || _renderingClipId.value != null || pipelineJob?.isActive == true) return
        pipelineStopped = false
        pipelineJob = viewModelScope.launch {
            val appCtx = getApplication<android.app.Application>()
            try {
                _rankingStatus.value = if (!customSrtUri.isNullOrBlank()) {
                    "Step 1/2: Fetching video & reading .SRT..."
                } else {
                    "Step 1/2: Fetching & transcribing whole video..."
                }
                val runId = app.database.clipRunDao().upsertRun(
                    ClipRunEntity(
                        title = if (isLocalUri) "Local video (captions only)" else "Captions only video",
                        sourceUri = sourceInput,
                        sourceIsUrl = !isLocalUri,
                        status = "queued",
                        progressPercent = 0,
                        stageMessage = "Starting captions only...",
                        profileId = settings.value.activeProfileId
                    )
                )
                Phase2PipelineRunner.run(
                    context = appCtx,
                    runDao = app.database.clipRunDao(),
                    runId = runId,
                    sourceInput = sourceInput,
                    isLocalUri = isLocalUri,
                    quality = quality,
                    language = language,
                    settings = settings.value,
                    isStopped = { pipelineStopped },
                    customSrtUri = customSrtUri,
                    keepForegroundAlive = true,
                    onUiUpdate = { ui -> _pipelineState.value = ui }
                )

                val doneUi = _pipelineState.value
                if (pipelineStopped || doneUi.stage != "done" || doneUi.transcriptPath == null) {
                    _rankingStatus.value = doneUi.errorMessage ?: "Pipeline stopped before burning captions."
                    com.example.core.media.PipelineForegroundService.stop(appCtx)
                    return@launch
                }

                com.example.core.media.PipelineForegroundService.start(
                    appCtx,
                    "ClipMint • Captions only",
                    "Burning captions onto full video..."
                )

                val transcript = try {
                    TranscriptJsonCodec.fromJson(File(doneUi.transcriptPath).readText())
                } catch (t: Throwable) {
                    val msg = "Failed to read transcript: ${t.message}"
                    _rankingStatus.value = msg
                    _renderMessage.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
                    return@launch
                }

                val runDir = Phase2PipelineRunner.getRunDir(appCtx, runId)
                val sourceFile = runDir.listFiles()?.firstOrNull {
                    it.isFile && it.name.startsWith("source.") &&
                        it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
                }
                if (sourceFile == null) {
                    val msg = "Source video file missing for captions-only render."
                    _rankingStatus.value = msg
                    _renderMessage.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
                    return@launch
                }

                val probedDuration = com.example.core.media.AudioProcessor.getMediaDurationSeconds(sourceFile)
                val fallbackDuration = transcript.words.maxOfOrNull { it.end }
                    ?: transcript.segments.maxOfOrNull { it.end }
                    ?: 0.0
                val fullDuration = if (probedDuration > 0.0) probedDuration else fallbackDuration
                if (fullDuration <= 0.0) {
                    val msg = "Could not determine video duration."
                    _rankingStatus.value = msg
                    _renderMessage.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
                    return@launch
                }

                val clipTitle = doneUi.title.ifBlank { "Captioned Video" }
                val baseEntity = ClipEntity(
                    runId = runId,
                    rank = 1,
                    title = clipTitle,
                    filePath = "",
                    startSeconds = 0.0,
                    endSeconds = fullDuration,
                    finalScore = 100,
                    hookScore = 0,
                    momentScore = 0,
                    lookScore = 0,
                    energyScore = 0,
                    paceScore = 0,
                    reason = "Full video captions only (no ranking or cutting).",
                    layout = "center"
                )
                val clipId = app.database.clipDao().upsertClip(baseEntity)
                val clip = baseEntity.copy(id = clipId)
                _renderingClipId.value = clip.id
                _rankingStatus.value = "Step 2/2: Burning captions onto full video ($aspectRatio)..."

                val baseDefaults = defaultEditOptions ?: com.example.data.local.EditDefaultsStore.load(appCtx)
                    .toClipEditOptions(
                        aspectRatio = aspectRatio,
                        isStreamContent = false,
                        hasStockKeys = false,
                        resolvedLogoPath = com.example.core.render.MediaLibraryManager.listLogos(appCtx).firstOrNull()?.absolutePath
                    )
                val captionOnlyOpts = baseDefaults.copy(
                    trimStartSeconds = null,
                    trimEndSeconds = null,
                    cutPauses = false,
                    cutFillers = false,
                    punchIns = false,
                    replayOpener = false,
                    showHookLine = false,
                    showPersistentTitle = false,
                    customTextOverlay = "",
                    autoBRoll = false,
                    bRollPath = null,
                    reactionOnBigMoment = false,
                    reactionEmoji = "",
                    reactionImagePath = null,
                    addSfx = false,
                    useCustomSfxAuto = false,
                    musicLevel = "off",
                    musicVolume = 0f,
                    musicPath = null,
                    layoutMode = if (baseDefaults.layoutMode == "stacked") "center" else baseDefaults.layoutMode,
                    aspectRatio = aspectRatio,
                    languageCode = language.code,
                    captionPreset = if (baseDefaults.captionPreset.equals("off", ignoreCase = true)) {
                        "bold"
                    } else {
                        baseDefaults.captionPreset
                    }
                )
                val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
                com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, clip.id, captionOnlyOpts)

                val renderRes = ClipRenderer.renderClip(
                    context = appCtx,
                    request = RenderRequest(
                        clipId = clip.id,
                        rank = clip.rank,
                        title = clip.title,
                        sourceVideo = sourceFile,
                        outputDir = clipsOutDir,
                        startSeconds = 0.0,
                        endSeconds = fullDuration,
                        aspectRatio = captionOnlyOpts.aspectRatio,
                        captionPreset = captionOnlyOpts.captionPreset,
                        captionSize = captionOnlyOpts.captionSize,
                        captionPlacement = captionOnlyOpts.captionPlacement,
                        words = transcript.words,
                        layoutMode = captionOnlyOpts.layoutMode,
                        encoderMode = settings.value.videoEncoder,
                        editOptions = captionOnlyOpts,
                        languageCode = language.code,
                        coolRenderMode = settings.value.coolRenderMode,
                        thermalGuardEnabled = settings.value.thermalGuardEnabled
                    ),
                    selfTest = selfTestReport.value
                ) { pct, msg ->
                    _renderMessage.value = "Captions only: $msg ($pct%)"
                    com.example.core.media.PipelineForegroundService.update(
                        appCtx,
                        "ClipMint • Captions only",
                        msg,
                        pct
                    )
                }

                renderRes.onSuccess { outcome ->
                    com.example.core.render.ClipThumbnailLoader.evictForClip(appCtx, clip.id)
                    app.database.clipDao().upsertClip(
                        clip.copy(
                            filePath = outcome.outputFile.absolutePath,
                            layout = outcome.layoutUsed
                        )
                    )
                    val summary = if (outcome.fallbackWarning != null) {
                        "Done with warning: ${outcome.fallbackWarning}"
                    } else {
                        "Done! Full captioned video ready in Your Clips."
                    }
                    _rankingStatus.value = summary
                    _renderMessage.value = summary
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ready", summary)
                }.onFailure { err ->
                    val msg = "Captions-only render failed: ${err.message ?: "unknown"}"
                    _rankingStatus.value = msg
                    _renderMessage.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
                }
                _renderingClipId.value = null
                onComplete()
            } catch (ce: kotlinx.coroutines.CancellationException) {
                _renderingClipId.value = null
                com.example.core.media.PipelineForegroundService.stop(appCtx)
                throw ce
            } catch (t: Throwable) {
                _renderingClipId.value = null
                val msg = "Unexpected error (${t.javaClass.simpleName}): ${t.message ?: "unknown"}"
                _rankingStatus.value = msg
                _renderMessage.value = msg
                com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
            }
        }
    }

    /**
     * Renders all unrendered clips in Your Clips sequentially inside a foreground service
     * so users can finish remaining clips without re-downloading or re-transcribing.
     */
    fun renderPendingClips() {
        if (_renderingClipId.value != null || pipelineJob?.isActive == true) return
        val pending = clips.value.filter { it.filePath.isBlank() || !File(it.filePath).exists() }
            .sortedWith(compareBy({ it.runId }, { it.rank }))
        if (pending.isEmpty()) return

        pipelineStopped = false
        pipelineJob = viewModelScope.launch {
            val appCtx = getApplication<android.app.Application>()
            var done = 0
            var lastErr: String? = null
            com.example.core.media.PipelineForegroundService.start(
                appCtx,
                "ClipMint • Rendering pending",
                "Preparing ${pending.size} clip(s)..."
            )
            try {
                for ((idx, clip) in pending.withIndex()) {
                    if (pipelineStopped) break
                    val (safeToRender, snap) = ThermalGuard.waitForSafeRenderWindow(
                        context = appCtx,
                        enabled = settings.value.thermalGuardEnabled,
                        coolModeEnabled = settings.value.coolRenderMode,
                        isStopped = { pipelineStopped },
                        onSnapshot = { _thermalSnapshot.value = it },
                        onWaitingMessage = { msg ->
                            _renderMessage.value = msg
                            com.example.core.media.PipelineForegroundService.update(
                                appCtx,
                                "ClipMint • Thermal Guard",
                                msg,
                                ((idx.toDouble() / pending.size) * 100).toInt()
                            )
                        }
                    )
                    if (!safeToRender) {
                        lastErr = "Paused safely by Thermal Guard (${snap.summary}). Tap 'Render pending' when your phone cools down."
                        _renderMessage.value = lastErr
                        break
                    }
                    _renderingClipId.value = clip.id
                    _renderMessage.value = "Rendering pending ${idx + 1}/${pending.size}: ${clip.title} (${snap.tempLabel})"
                    com.example.core.media.PipelineForegroundService.update(
                        appCtx,
                        "ClipMint • Rendering (${idx + 1}/${pending.size})",
                        "${clip.title} • ${snap.level.label}",
                        ((idx.toDouble() / pending.size) * 100).toInt()
                    )
                    val runDir = Phase2PipelineRunner.getRunDir(appCtx, clip.runId)
                    val sourceFile = runDir.listFiles()?.firstOrNull {
                        it.isFile && it.name.startsWith("source.") &&
                            it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
                    }
                    if (sourceFile == null) {
                        lastErr = "Source video missing for clip #${clip.rank}."
                        continue
                    }
                    val transcriptFile = File(runDir, "transcript.json")
                    val words = if (transcriptFile.exists()) {
                        try {
                            TranscriptJsonCodec.fromJson(transcriptFile.readText()).words.filter { w ->
                                w.end >= (clip.startSeconds - 1.0) && w.start <= (clip.endSeconds + 1.0)
                            }
                        } catch (_: Exception) {
                            emptyList()
                        }
                    } else emptyList()
                    val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
                    val opts = com.example.data.model.ClipEditOptions.loadForClip(clipsOutDir, clip.id)

                    val res = ClipRenderer.renderClip(
                        context = appCtx,
                        request = RenderRequest(
                            clipId = clip.id,
                            rank = clip.rank,
                            title = clip.title,
                            sourceVideo = sourceFile,
                            outputDir = clipsOutDir,
                            startSeconds = clip.startSeconds,
                            endSeconds = clip.endSeconds,
                            aspectRatio = opts.aspectRatio,
                            captionPreset = opts.captionPreset,
                            captionSize = opts.captionSize,
                            captionPlacement = opts.captionPlacement,
                            words = words,
                            layoutMode = if (opts.layoutMode == "auto") clip.layout else opts.layoutMode,
                            encoderMode = settings.value.videoEncoder,
                            editOptions = opts,
                            languageCode = opts.languageCode,
                            coolRenderMode = settings.value.coolRenderMode,
                            thermalGuardEnabled = settings.value.thermalGuardEnabled
                        ),
                        selfTest = selfTestReport.value
                    ) { pct, msg ->
                        _renderMessage.value = "Pending ${idx + 1}/${pending.size}: $msg ($pct%)"
                    }
                    res.onSuccess { outcome ->
                        app.database.clipDao().upsertClip(
                            clip.copy(
                                filePath = outcome.outputFile.absolutePath,
                                layout = outcome.layoutUsed
                            )
                        )
                        done++
                        outcome.fallbackWarning?.let { warn ->
                            lastErr = "Clip #${clip.rank}: $warn"
                            _renderMessage.value = lastErr
                        }
                    }.onFailure { err ->
                        lastErr = "Clip #${clip.rank}: ${err.message}"
                    }
                    val afterSnap = ThermalGuard.readSnapshot(appCtx)
                    _thermalSnapshot.value = afterSnap
                    if (idx < pending.lastIndex) {
                        val coolMs = ThermalGuard.recommendedCooldownMs(afterSnap.level, settings.value.coolRenderMode)
                        _renderMessage.value = "Cooling down (${coolMs / 1000}s • ${afterSnap.summary})..."
                        System.gc()
                        kotlinx.coroutines.delay(coolMs)
                    }
                }
                val msg = if (lastErr != null) {
                    "Rendered $done/${pending.size}. $lastErr"
                } else {
                    "Rendered $done/${pending.size} pending clip(s)!"
                }
                _renderMessage.value = msg
                com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ready", msg)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                com.example.core.media.PipelineForegroundService.stop(appCtx)
                throw ce
            } catch (t: Throwable) {
                val msg = "Render error (${t.javaClass.simpleName}): ${t.message ?: "unknown"}"
                _renderMessage.value = msg
                com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint failed", msg)
            } finally {
                _renderingClipId.value = null
            }
        }
    }

    fun resumeUnfinishedRun(run: ClipRunEntity) {
        val runDir = Phase2PipelineRunner.getRunDir(getApplication(), run.id)
        val metaFile = File(runDir, "meta.json")
        var quality = VideoQuality.P1080
        var language = SpokenLanguage.EN
        if (metaFile.exists()) {
            try {
                val obj = JSONObject(metaFile.readText())
                quality = VideoQuality.fromId(obj.optString("quality"))
                language = SpokenLanguage.fromCode(obj.optString("language"))
            } catch (_: Exception) {
                // Use defaults
            }
        }
        startPhase2Run(
            sourceInput = run.sourceUri,
            isLocalUri = !run.sourceIsUrl,
            quality = quality,
            language = language,
            existingRunId = run.id
        )
    }

    fun stopActiveRun() {
        pipelineStopped = true
        val activeId = _pipelineState.value.runId
        if (activeId > 0L) {
            SourceDownloader.cancel("run_$activeId")
            MediaEngineManager.cancelFfmpeg("run_${activeId}_audio")
            MediaEngineManager.cancelFfmpeg("run_${activeId}_split")
            MediaEngineManager.cancelFfmpeg("rank_scene_${activeId}_visual")
            MediaEngineManager.cancelFfmpeg("rank_scene_${activeId}_silence")
        }
        val activeRenderId = _renderingClipId.value
        if (activeRenderId != null) {
            MediaEngineManager.cancelFfmpeg("render_${activeRenderId}_enh")
            MediaEngineManager.cancelFfmpeg("render_${activeRenderId}")
            MediaEngineManager.cancelFfmpeg("render_${activeRenderId}_plain")
        }
        pipelineJob?.cancel()
        com.example.core.media.PipelineForegroundService.stop(getApplication())
    }

    // Phase 3 state
    private val _parsedPrompt = MutableStateFlow(ParsedPromptOptions())
    val parsedPrompt: StateFlow<ParsedPromptOptions> = _parsedPrompt.asStateFlow()

    private val _rankingInProgress = MutableStateFlow(false)
    val rankingInProgress: StateFlow<Boolean> = _rankingInProgress.asStateFlow()

    private val _rankingStatus = MutableStateFlow<String?>(null)
    val rankingStatus: StateFlow<String?> = _rankingStatus.asStateFlow()

    private val _sampleDownloading = MutableStateFlow(false)
    val sampleDownloading: StateFlow<Boolean> = _sampleDownloading.asStateFlow()

    fun downloadTestVideo(onReady: (Uri) -> Unit, onStatus: (String) -> Unit) {
        if (_sampleDownloading.value) return
        viewModelScope.launch {
            _sampleDownloading.value = true
            onStatus("Downloading sample test video...")
            val res = SampleVideoDownloader.downloadTestVideo(getApplication())
            res.onSuccess { uri ->
                onStatus("Test video saved on device & selected.")
                onReady(uri)
            }.onFailure { err ->
                onStatus(err.message ?: "Failed to download test video.")
            }
            _sampleDownloading.value = false
        }
    }

    fun parsePrompt(prompt: String, defaultClips: Int = 5) {
        val local = PromptParser.parseLocal(prompt, defaultClips)
        _parsedPrompt.value = local
        if (prompt.isBlank()) return
        val currentSettings = settings.value
        if (!currentSettings.hasKeyFor(currentSettings.primaryProvider)) return

        viewModelScope.launch {
            try {
                val layoutPrompt = ClipMintPrompts.buildLayoutPrompt(
                    userPrompt = prompt,
                    defaultClips = defaultClips,
                    fontsList = "Montserrat Black, Anton, Bebas Neue, Poppins Black, Archivo Black, Lilita One, Luckiest Guy, Bangers, Permanent Marker, Bungee"
                )
                val res = LlmClient.generateText(
                    settings = currentSettings,
                    systemPrompt = "You parse user video clipping requests into JSON settings.",
                    userPrompt = layoutPrompt,
                    temperature = 0.1
                )
                res.onSuccess { resp ->
                    _parsedPrompt.value = PromptParser.mergeWithLlmJson(local, resp.text)
                }
            } catch (_: Throwable) {
                // Keep local parsed plan safely
            }
        }
    }

    fun savePrompt(promptText: String) {
        val trimmed = promptText.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            app.database.savedPromptDao().insertPrompt(
                SavedPromptEntity(
                    label = trimmed.take(32),
                    promptText = trimmed
                )
            )
        }
    }

    fun rankCurrentTranscript(
        userPrompt: String,
        explicitKind: String?,
        onDone: (Int) -> Unit
    ) {
        if (_rankingInProgress.value) return
        val ui = _pipelineState.value
        val transcriptPath = ui.transcriptPath ?: return
        val transcriptFile = File(transcriptPath)
        if (!transcriptFile.exists()) {
            _rankingStatus.value = "Transcript file not found."
            return
        }

        viewModelScope.launch {
            val appCtx = getApplication<android.app.Application>()
            _rankingInProgress.value = true
            _rankingStatus.value = "Starting ranking..."
            com.example.core.media.PipelineForegroundService.start(
                appCtx,
                "ClipMint • Ranking highlights",
                "Analyzing scenes & transcript..."
            )
            try {
                val localOptions = PromptParser.parseLocal(userPrompt, _parsedPrompt.value.numClips ?: 5)
                val cached = _parsedPrompt.value
                val mergedOptions = localOptions.copy(
                    numClips = localOptions.numClips ?: cached.numClips,
                    minClipSeconds = localOptions.minClipSeconds ?: cached.minClipSeconds,
                    maxClipSeconds = localOptions.maxClipSeconds ?: cached.maxClipSeconds,
                    aspectRatio = localOptions.aspectRatio ?: cached.aspectRatio,
                    contentKind = localOptions.contentKind ?: cached.contentKind,
                    layout = localOptions.layout ?: cached.layout,
                    captionPreset = localOptions.captionPreset ?: cached.captionPreset,
                    captionPosition = localOptions.captionPosition ?: cached.captionPosition,
                    captionSize = localOptions.captionSize ?: cached.captionSize,
                    cutPauses = localOptions.cutPauses ?: cached.cutPauses,
                    punchIns = localOptions.punchIns ?: cached.punchIns,
                    emoji = localOptions.emoji ?: cached.emoji,
                    titleOnScreen = localOptions.titleOnScreen ?: cached.titleOnScreen,
                    hookLine = localOptions.hookLine ?: cached.hookLine
                )
                val transcript = try {
                    TranscriptJsonCodec.fromJson(transcriptFile.readText())
                } catch (t: Throwable) {
                    val msg = "Failed to read transcript: ${t.message}"
                    _rankingStatus.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ranking failed", msg)
                    return@launch
                }
                val runDir = Phase2PipelineRunner.getRunDir(appCtx, ui.runId)
                val sourceFile = runDir.listFiles()?.firstOrNull {
                    it.isFile && it.name.startsWith("source.") &&
                        it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
                }
                val result = HighlightRanker.rankTranscript(
                    settings = settings.value,
                    runDir = runDir,
                    runId = ui.runId,
                    videoTitle = ui.title.ifBlank { "Video" },
                    transcript = transcript,
                    userPrompt = userPrompt,
                    parsedOptions = mergedOptions,
                    explicitKind = explicitKind,
                    context = appCtx,
                    sourceVideoFile = sourceFile,
                    onProgress = { msg ->
                        _rankingStatus.value = msg
                        com.example.core.media.PipelineForegroundService.update(appCtx, "ClipMint • Ranking", msg, 25)
                    }
                )
                result.onSuccess { ranked ->
                    val entities = HighlightRanker.toClipEntities(ui.runId, ranked)
                    entities.forEach { entity ->
                        app.database.clipDao().upsertClip(entity)
                    }
                    val msg = "Ranked ${ranked.size} highlight(s)! Open Your Clips tab."
                    _rankingStatus.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ranking ready", msg)
                    onDone(ranked.size)
                }.onFailure { err ->
                    val msg = err.message ?: "Ranking failed."
                    _rankingStatus.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ranking failed", msg)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                com.example.core.media.PipelineForegroundService.stop(appCtx)
                throw ce
            } catch (t: Throwable) {
                val msg = "Ranking crashed (${t.javaClass.simpleName}): ${t.message ?: "unknown error"}"
                _rankingStatus.value = msg
                com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint ranking failed", msg)
            } finally {
                _rankingInProgress.value = false
            }
        }
    }

    // Phase 4 & 5 state
    private val _renderingClipId = MutableStateFlow<Long?>(null)
    val renderingClipId: StateFlow<Long?> = _renderingClipId.asStateFlow()

    private val _renderMessage = MutableStateFlow<String?>(null)
    val renderMessage: StateFlow<String?> = _renderMessage.asStateFlow()

    private val _batchZipInProgress = MutableStateFlow(false)
    val batchZipInProgress: StateFlow<Boolean> = _batchZipInProgress.asStateFlow()

    private val _batchZipMessage = MutableStateFlow<String?>(null)
    val batchZipMessage: StateFlow<String?> = _batchZipMessage.asStateFlow()

    private val _lastBatchZipFile = MutableStateFlow<File?>(null)
    val lastBatchZipFile: StateFlow<File?> = _lastBatchZipFile.asStateFlow()

    private val _lastBatchZipResult = MutableStateFlow<BatchZipResult?>(null)
    val lastBatchZipResult: StateFlow<BatchZipResult?> = _lastBatchZipResult.asStateFlow()

    private val _activePlayerClipId = MutableStateFlow<Long?>(null)
    val activePlayerClipId: StateFlow<Long?> = _activePlayerClipId.asStateFlow()

    private val _activeClipEdits = MutableStateFlow(com.example.data.model.ClipEditOptions())
    val activeClipEdits: StateFlow<com.example.data.model.ClipEditOptions> = _activeClipEdits.asStateFlow()

    private val _activeClipWords = MutableStateFlow<List<com.example.core.media.TranscriptWord>>(emptyList())
    val activeClipWords: StateFlow<List<com.example.core.media.TranscriptWord>> = _activeClipWords.asStateFlow()

    private val _bRollFetching = MutableStateFlow(false)
    val bRollFetching: StateFlow<Boolean> = _bRollFetching.asStateFlow()

    private val _bRollStatus = MutableStateFlow<String?>(null)
    val bRollStatus: StateFlow<String?> = _bRollStatus.asStateFlow()

    // Phase 6 Boost state
    private val _activeBoostClip = MutableStateFlow<ClipEntity?>(null)
    val activeBoostClip: StateFlow<ClipEntity?> = _activeBoostClip.asStateFlow()

    private val _activeBoostData = MutableStateFlow(com.example.core.boost.ClipBoostData())
    val activeBoostData: StateFlow<com.example.core.boost.ClipBoostData> = _activeBoostData.asStateFlow()

    private val _boostGenerating = MutableStateFlow(false)
    val boostGenerating: StateFlow<Boolean> = _boostGenerating.asStateFlow()

    private val _boostStatus = MutableStateFlow<String?>(null)
    val boostStatus: StateFlow<String?> = _boostStatus.asStateFlow()

    fun openBoostForClip(clip: ClipEntity) {
        _activeBoostClip.value = clip
        _boostStatus.value = null
        val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
        val clipsOutDir = File(runDir, "clips")
        _activeBoostData.value = com.example.core.boost.ClipBoostData.loadForClip(clipsOutDir, clip.id)
    }

    fun closeBoostSheet() {
        _activeBoostClip.value = null
        _boostStatus.value = null
    }

    fun updateActiveBoostData(clip: ClipEntity, data: com.example.core.boost.ClipBoostData) {
        _activeBoostData.value = data
        val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
        val clipsOutDir = File(runDir, "clips")
        com.example.core.boost.ClipBoostData.saveForClip(clipsOutDir, data)
    }

    fun generateBoostForClip(clip: ClipEntity) {
        if (_boostGenerating.value) return
        viewModelScope.launch {
            _boostGenerating.value = true
            _boostStatus.value = "Writing Shorts, Reels & TikTok copy..."
            val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
            val transcriptFile = File(runDir, "transcript.json")
            val snippet = if (transcriptFile.exists()) {
                try {
                    TranscriptJsonCodec.fromJson(transcriptFile.readText()).words
                        .filter { it.end >= clip.startSeconds && it.start <= clip.endSeconds }
                        .joinToString(" ") { it.word }
                } catch (_: Exception) {
                    clip.title
                }
            } else clip.title

            val res = com.example.core.boost.BoostGenerator.generateBoost(
                settings = settings.value,
                clipId = clip.id,
                clipTitle = clip.title,
                viralityReason = clip.reason,
                transcriptSnippet = snippet,
                existing = _activeBoostData.value
            )
            res.onSuccess { generated ->
                updateActiveBoostData(clip, generated)
                _boostStatus.value = "Packaging ready! Tap Copy or Share."
            }.onFailure { err ->
                _boostStatus.value = err.message ?: "Boost generation failed."
            }
            _boostGenerating.value = false
        }
    }

    fun selectClipForPlayer(clipId: Long) {
        _activePlayerClipId.value = clipId
        _bRollStatus.value = null
        val clip = clips.value.firstOrNull { it.id == clipId } ?: return
        val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
        val clipsOutDir = File(runDir, "clips")
        _activeClipEdits.value = com.example.data.model.ClipEditOptions.loadForClip(clipsOutDir, clip.id)

        val transcriptFile = File(runDir, "transcript.json")
        _activeClipWords.value = if (transcriptFile.exists()) {
            try {
                TranscriptJsonCodec.fromJson(transcriptFile.readText()).words.filter { w ->
                    w.end >= clip.startSeconds && w.start <= clip.endSeconds
                }
            } catch (_: Exception) {
                emptyList()
            }
        } else emptyList()
    }

    fun updateActiveClipEdits(clip: ClipEntity, options: com.example.data.model.ClipEditOptions) {
        _activeClipEdits.value = options
        val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
        val clipsOutDir = File(runDir, "clips")
        com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, clip.id, options)
    }

    fun fetchBRollForActiveClip(clip: ClipEntity, query: String) {
        if (_bRollFetching.value) return
        viewModelScope.launch {
            _bRollFetching.value = true
            _bRollStatus.value = "Searching Pexels / Pixabay..."
            val bRollDir = com.example.core.render.MediaLibraryManager.brollDir(getApplication())
            val res = com.example.core.render.BRollFetcher.fetchBRoll(
                query = query,
                destDir = bRollDir,
                pexelsKey = settings.value.pexelsKey,
                pixabayKey = settings.value.pixabayKey
            )
            res.onSuccess { bRoll ->
                val updated = _activeClipEdits.value.copy(
                    bRollQuery = query,
                    bRollPath = bRoll.file.absolutePath
                )
                updateActiveClipEdits(clip, updated)
                _bRollStatus.value = "Loaded from ${bRoll.source} (${bRoll.credit})."
            }.onFailure { err ->
                _bRollStatus.value = err.message ?: "B-roll fetch failed."
            }
            _bRollFetching.value = false
        }
    }

    fun renderClip(
        clip: ClipEntity,
        captionPreset: String = "bold",
        aspectRatio: String = "9:16",
        editOptionsOverride: com.example.data.model.ClipEditOptions? = null
    ) {
        if (_renderingClipId.value != null) return
        viewModelScope.launch {
            val appCtx = getApplication<android.app.Application>()
            _renderingClipId.value = clip.id
            _renderMessage.value = "Preparing render..."
            com.example.core.media.PipelineForegroundService.start(
                appCtx,
                "ClipMint • Rendering clip #${clip.rank}",
                clip.title
            )
            try {
                val runDir = Phase2PipelineRunner.getRunDir(appCtx, clip.runId)
                val sourceFile = runDir.listFiles()
                    ?.firstOrNull {
                        it.isFile && it.name.startsWith("source.") &&
                            it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
                    }
                if (sourceFile == null) {
                    _renderMessage.value = "Source video not found in run folder."
                    return@launch
                }
                val transcriptFile = File(runDir, "transcript.json")
                val words = if (transcriptFile.exists()) {
                    try {
                        TranscriptJsonCodec.fromJson(transcriptFile.readText()).words.filter { w ->
                            w.end >= (clip.startSeconds - 1.0) && w.start <= (clip.endSeconds + 1.0)
                        }
                    } catch (_: Exception) {
                        emptyList()
                    }
                } else emptyList()

                val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
                val opts = editOptionsOverride ?: com.example.data.model.ClipEditOptions.loadForClip(clipsOutDir, clip.id)
                    .copy(captionPreset = captionPreset, aspectRatio = aspectRatio)
                com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, clip.id, opts)

                val result = ClipRenderer.renderClip(
                    context = appCtx,
                    request = RenderRequest(
                        clipId = clip.id,
                        rank = clip.rank,
                        title = clip.title,
                        sourceVideo = sourceFile,
                        outputDir = clipsOutDir,
                        startSeconds = clip.startSeconds,
                        endSeconds = clip.endSeconds,
                        aspectRatio = opts.aspectRatio,
                        captionPreset = opts.captionPreset,
                        captionSize = opts.captionSize,
                        captionPlacement = opts.captionPlacement,
                        words = words,
                        layoutMode = if (opts.layoutMode == "auto") clip.layout else opts.layoutMode,
                        encoderMode = settings.value.videoEncoder,
                        editOptions = opts,
                        languageCode = opts.languageCode,
                        coolRenderMode = settings.value.coolRenderMode,
                        thermalGuardEnabled = settings.value.thermalGuardEnabled
                    ),
                    selfTest = selfTestReport.value
                ) { pct, msg ->
                    _renderMessage.value = "$msg ($pct%)"
                    com.example.core.media.PipelineForegroundService.update(appCtx, "ClipMint • Rendering #${clip.rank}", msg, pct)
                }

                result.onSuccess { outcome ->
                    com.example.core.render.ClipThumbnailLoader.evictForClip(appCtx, clip.id)
                    app.database.clipDao().upsertClip(
                        clip.copy(
                            filePath = outcome.outputFile.absolutePath,
                            layout = outcome.layoutUsed
                        )
                    )
                    val extrasNote = if (outcome.appliedExtras.isNotEmpty()) {
                        " • ${outcome.appliedExtras.joinToString(", ")}"
                    } else ""
                    val msg = when {
                        outcome.fallbackWarning != null ->
                            "Rendered (${outcome.encoderUsed}) — ${outcome.fallbackWarning}"
                        outcome.captionsBurned ->
                            "Rendered with captions (${outcome.encoderUsed})$extrasNote."
                        else ->
                            "Rendered (${outcome.encoderUsed}; captions skipped)$extrasNote."
                    }
                    _renderMessage.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint rendered #${clip.rank}", msg)
                }.onFailure { err ->
                    val msg = err.message ?: "Render failed."
                    _renderMessage.value = msg
                    com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint render failed", msg)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                com.example.core.media.PipelineForegroundService.stop(appCtx)
                throw ce
            } catch (t: Throwable) {
                val msg = "Render error (${t.javaClass.simpleName}): ${t.message ?: "unknown"}"
                _renderMessage.value = msg
                com.example.core.media.PipelineForegroundService.finish(appCtx, "ClipMint render failed", msg)
            } finally {
                _renderingClipId.value = null
            }
        }
    }

    fun applyFrameToRun(
        sourceClip: ClipEntity,
        frameOptions: com.example.data.model.ClipEditOptions,
        onResult: (String) -> Unit
    ) {
        viewModelScope.launch {
            val appCtx = getApplication<ClipMintApp>()
            val runDir = Phase2PipelineRunner.getRunDir(appCtx, sourceClip.runId)
            val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
            val runClips = clips.value.filter { it.runId == sourceClip.runId }
            runClips.forEach { target ->
                val existing = com.example.data.model.ClipEditOptions.loadForClip(clipsOutDir, target.id)
                val updated = existing.copy(
                    aspectRatio = frameOptions.aspectRatio,
                    layoutMode = frameOptions.layoutMode,
                    frameCropX = frameOptions.frameCropX,
                    webcamBoxLeft = frameOptions.webcamBoxLeft,
                    webcamBoxTop = frameOptions.webcamBoxTop,
                    webcamBoxWidth = frameOptions.webcamBoxWidth,
                    webcamBoxHeight = frameOptions.webcamBoxHeight
                )
                com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, target.id, updated)
            }
            onResult("Saved framing for ${runClips.size} clip(s) in this run.")
        }
    }

    fun saveClipToGallery(clip: ClipEntity, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val file = File(clip.filePath)
            if (!file.exists()) {
                onResult("Clip file missing — render first.")
                return@launch
            }
            val res = ClipRenderer.saveToMoviesGallery(getApplication(), file, clip.title)
            res.onSuccess {
                onResult("Saved to Movies/ClipMint!")
            }.onFailure {
                onResult(it.message ?: "Save failed.")
            }
        }
    }

    fun downloadAllClipsAsZip(clipsToExport: List<ClipEntity>, onResult: (String) -> Unit = {}) {
        if (_batchZipInProgress.value) return
        viewModelScope.launch {
            _batchZipInProgress.value = true
            _batchZipMessage.value = "Preparing batch ZIP..."
            _lastBatchZipFile.value = null
            _lastBatchZipResult.value = null
            try {
                val res = BatchZipExporter.exportClipsToZip(
                    context = getApplication(),
                    clips = clipsToExport
                ) { _, _, msg ->
                    _batchZipMessage.value = msg
                }
                res.onSuccess { info ->
                    val sizeText = BatchZipExporter.formatSizeMb(info.totalBytes)
                    val summary = "Saved ${info.clipCount} clip(s) + .txt titles, descriptions & hashtags ($sizeText) → ${info.savedDisplayPath}"
                    _batchZipMessage.value = summary
                    _lastBatchZipFile.value = info.shareableZipFile
                    _lastBatchZipResult.value = info
                    onResult("ZIP saved to ${info.savedDisplayPath}")
                }.onFailure { err ->
                    val msg = err.message ?: "Batch ZIP export failed."
                    _batchZipMessage.value = msg
                    onResult(msg)
                }
            } catch (t: Throwable) {
                val msg = t.message ?: "Batch ZIP error (${t.javaClass.simpleName})"
                _batchZipMessage.value = msg
                onResult(msg)
            } finally {
                _batchZipInProgress.value = false
            }
        }
    }

    fun saveZipToUri(zipFile: File, targetUri: Uri, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val res = BatchZipExporter.copyZipToUri(getApplication(), zipFile, targetUri)
            res.onSuccess {
                val msg = "Saved ${zipFile.name} to selected folder!"
                _batchZipMessage.value = msg
                onResult(msg)
            }.onFailure { err ->
                val msg = err.message ?: "Could not save ZIP to selected folder."
                _batchZipMessage.value = msg
                onResult(msg)
            }
        }
    }

    fun deleteClip(clip: ClipEntity) {
        viewModelScope.launch {
            if (clip.filePath.isNotBlank()) {
                try { File(clip.filePath).delete() } catch (_: Exception) {}
            }
            com.example.core.render.ClipThumbnailLoader.evictForClip(getApplication(), clip.id)
            app.database.clipDao().deleteClip(clip)
        }
    }

    fun deleteRun(runId: Long) {
        viewModelScope.launch {
            val runClips = clips.value.filter { it.runId == runId }
            runClips.forEach { clip ->
                if (clip.filePath.isNotBlank()) {
                    try { File(clip.filePath).delete() } catch (_: Exception) {}
                }
                com.example.core.render.ClipThumbnailLoader.evictForClip(getApplication(), clip.id)
                app.database.clipDao().deleteClip(clip)
            }
            val runDir = Phase2PipelineRunner.getRunDir(getApplication(), runId)
            try {
                if (runDir.exists()) runDir.deleteRecursively()
            } catch (_: Exception) {}
            val runEntity = runs.value.firstOrNull { it.id == runId }
            if (runEntity != null) {
                app.database.clipRunDao().deleteRun(runEntity)
            }
        }
    }

    fun clearPipelineCard() {
        _pipelineState.value = PipelineProgressUi()
    }

    fun testGroqWhisper() {
        viewModelScope.launch {
            _whisperTestResult.value = WhisperTestResult.Testing
            val groqKey = settings.value.effectiveGroqKey()
            _whisperTestResult.value = WhisperTranscriber.verifyGroqWhisperAccess(groqKey)
        }
    }

    private var initialCheckScheduled = false

    fun triggerFirstLaunchSelfTestIfNeeded() {
        if (initialCheckScheduled) return
        initialCheckScheduled = true
        viewModelScope.launch {
            if (!selfTestReport.value.completed) {
                runSelfTest()
            }
            val lastCheck = settings.value.lastYtDlpUpdateCheckMillis
            val oneWeekMs = 7L * 24L * 60L * 60L * 1000L
            if (lastCheck == 0L || System.currentTimeMillis() - lastCheck > oneWeekMs) {
                settingsRepo.markYtDlpUpdateChecked()
            }
        }
    }

    fun runSelfTest() {
        if (_selfTestRunning.value) return
        viewModelScope.launch {
            _selfTestRunning.value = true
            val report = MediaEngineManager.runSelfTest(getApplication())
            settingsRepo.saveSelfTestReport(report)
            _selfTestRunning.value = false
        }
    }

    fun updateYtDlpEngine() {
        if (_ytDlpUpdating.value) return
        viewModelScope.launch {
            _ytDlpUpdating.value = true
            _ytDlpUpdateStatus.value = "Checking downloader updates..."
            val result = MediaEngineManager.updateYtDlp(getApplication())
            _ytDlpUpdateStatus.value = when (result) {
                is YtDlpUpdateResult.Updated -> result.message
                is YtDlpUpdateResult.AlreadyLatest -> result.message
                is YtDlpUpdateResult.Failed -> result.message
            }
            settingsRepo.markYtDlpUpdateChecked()
            _ytDlpUpdating.value = false
            // Refresh self-test version readout
            runSelfTest()
        }
    }

    fun completeFirstRun(
        provider: AiProvider,
        primaryKey: String,
        groqKey: String
    ) {
        viewModelScope.launch {
            settingsRepo.completeFirstRun(provider, primaryKey, groqKey)
        }
    }

    fun skipFirstRun() {
        viewModelScope.launch { settingsRepo.skipFirstRun() }
    }

    fun setPrimaryProvider(provider: AiProvider) {
        viewModelScope.launch { settingsRepo.savePrimaryProvider(provider) }
    }

    fun saveApiKey(provider: AiProvider, key: String) {
        viewModelScope.launch {
            settingsRepo.saveApiKey(provider, key)
            LlmClient.resetCaches()
            _keyTestResults.update { it - provider }
        }
    }

    fun saveSpareGeminiKeys(rawLines: String) {
        viewModelScope.launch {
            settingsRepo.saveSpareGeminiKeys(rawLines)
            LlmClient.resetCaches()
        }
    }

    fun saveSpareGroqKeys(rawLines: String) {
        viewModelScope.launch {
            settingsRepo.saveSpareGroqKeys(rawLines)
            LlmClient.resetCaches()
        }
    }

    fun savePexelsKey(key: String) {
        viewModelScope.launch { settingsRepo.savePexelsKey(key) }
    }

    fun savePixabayKey(key: String) {
        viewModelScope.launch { settingsRepo.savePixabayKey(key) }
    }

    fun saveModelId(provider: AiProvider, modelId: String) {
        viewModelScope.launch {
            settingsRepo.saveModelId(provider, modelId)
            LlmClient.resetCaches()
        }
    }

    fun setTranscriptionEngine(engine: TranscriptionEngine) {
        viewModelScope.launch { settingsRepo.saveTranscriptionEngine(engine) }
    }

    fun setThermalGuardEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveThermalGuard(enabled)
            refreshThermalSnapshot()
        }
    }

    fun setCoolRenderMode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepo.saveCoolRenderMode(enabled)
            refreshThermalSnapshot()
        }
    }

    fun setChunkConfig(minutes: Int, overlapSeconds: Int) {
        viewModelScope.launch { settingsRepo.saveChunkConfig(minutes, overlapSeconds) }
    }

    fun setVideoEncoder(mode: VideoEncoderMode) {
        viewModelScope.launch { settingsRepo.saveVideoEncoder(mode) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepo.saveThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { settingsRepo.saveLanguage(language) }
    }

    fun setDailyApiCap(cap: Int) {
        viewModelScope.launch { settingsRepo.saveDailyApiCap(cap) }
    }

    fun addChannelProfile(name: String, defaultCaptionPreset: String, logoCorner: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val id = db.channelProfileDao().upsertProfile(
                com.example.data.local.ChannelProfileEntity(
                    name = clean.take(40),
                    defaultCaptionPreset = defaultCaptionPreset,
                    logoCorner = logoCorner
                )
            )
            settingsRepo.saveActiveProfileId(id)
        }
    }

    fun selectChannelProfile(profileId: Long) {
        viewModelScope.launch { settingsRepo.saveActiveProfileId(profileId) }
    }

    fun deleteChannelProfile(profile: com.example.data.local.ChannelProfileEntity) {
        viewModelScope.launch {
            db.channelProfileDao().deleteProfile(profile)
            if (settings.value.activeProfileId == profile.id) {
                val fallback = channelProfiles.value.firstOrNull { it.id != profile.id }?.id ?: 1L
                settingsRepo.saveActiveProfileId(fallback)
            }
        }
    }

    fun testProviderKey(provider: AiProvider, keyOverride: String? = null) {
        viewModelScope.launch {
            _keyTestResults.update { it + (provider to KeyTestResult.Testing) }
            val currentSettings = settings.value
            val keyToUse = keyOverride ?: currentSettings.apiKeys[provider].orEmpty()
            val result = ApiKeyTester.testKey(
                provider = provider,
                apiKey = keyToUse
            )
            _keyTestResults.update { it + (provider to result) }
        }
    }

    fun clearSpaceEstimateBytes(): Long {
        val ctx = getApplication<Application>()
        var total = 0L
        ctx.cacheDir.listFiles()?.forEach { entry ->
            if (AppStorage.shouldClearCacheEntry(entry)) total += entrySize(entry)
        }
        AppStorage.allSourceDirs(ctx).forEach { dir ->
            total += dirSize(dir)
        }
        AppStorage.allRunsBaseDirs(ctx).forEach { baseDir ->
            baseDir.listFiles()?.forEach { runDir ->
                if (runDir.isDirectory && runDir.name.startsWith("run_")) {
                    runDir.listFiles()?.forEach { entry ->
                        if (AppStorage.isDisposableRunEntry(entry)) {
                            total += entrySize(entry)
                        }
                    }
                }
            }
        }
        return total
    }

    fun clearTemporarySpace(onDone: (String) -> Unit) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val freedMb = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                val before = clearSpaceEstimateBytes()
                ctx.cacheDir.listFiles()?.forEach { entry ->
                    if (AppStorage.shouldClearCacheEntry(entry)) {
                        runCatching { entry.deleteRecursively() }
                    }
                }
                AppStorage.allSourceDirs(ctx).forEach { dir ->
                    dir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
                }
                AppStorage.allRunsBaseDirs(ctx).forEach { baseDir ->
                    baseDir.listFiles()?.forEach { runDir ->
                        if (runDir.isDirectory && runDir.name.startsWith("run_")) {
                            runDir.listFiles()?.forEach { entry ->
                                if (AppStorage.isDisposableRunEntry(entry)) {
                                    runCatching { entry.deleteRecursively() }
                                }
                            }
                        }
                    }
                }
                before / (1024.0 * 1024.0)
            }
            onDone(
                String.format(
                    "Cleared %.1f MB of used videos, .SRT & temp files. Kept SFX, reactions, music, B-roll, clips & transcripts safe.",
                    freedMb
                )
            )
        }
    }

    private fun entrySize(entry: java.io.File): Long =
        if (entry.isDirectory) dirSize(entry) else if (entry.exists()) entry.length() else 0L

    private fun dirSize(dir: java.io.File): Long {
        if (!dir.exists()) return 0L
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }
}
