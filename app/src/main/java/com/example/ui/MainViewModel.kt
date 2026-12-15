package com.example.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ClipMintApp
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
import com.example.core.render.ClipRenderer
import com.example.core.render.RenderRequest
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

    private val _cookiesImported = MutableStateFlow(SourceDownloader.hasCookiesFile(application))
    val cookiesImported: StateFlow<Boolean> = _cookiesImported.asStateFlow()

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
        existingRunId: Long? = null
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
        defaultClipCount: Int,
        defaultEditOptions: com.example.data.model.ClipEditOptions? = null,
        onComplete: (Int) -> Unit = {}
    ) {
        if (pipelineJob?.isActive == true) return
        pipelineStopped = false
        pipelineJob = viewModelScope.launch {
            _rankingStatus.value = "Step 1/4: Fetching & transcribing..."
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
                context = getApplication(),
                runDao = app.database.clipRunDao(),
                runId = runId,
                sourceInput = sourceInput,
                isLocalUri = isLocalUri,
                quality = quality,
                language = language,
                settings = settings.value,
                isStopped = { pipelineStopped },
                onUiUpdate = { ui -> _pipelineState.value = ui }
            )

            val doneUi = _pipelineState.value
            if (pipelineStopped || doneUi.stage != "done" || doneUi.transcriptPath == null) {
                _rankingStatus.value = doneUi.errorMessage ?: "Pipeline stopped before ranking."
                return@launch
            }

            // Step 2: Rank highlights using selected defaultClipCount and prompt
            _rankingInProgress.value = true
            _rankingStatus.value = "Step 3/4: Ranking $defaultClipCount highlight(s)..."
            val transcriptFile = File(doneUi.transcriptPath)
            val transcript = try {
                TranscriptJsonCodec.fromJson(transcriptFile.readText())
            } catch (e: Exception) {
                _rankingStatus.value = "Failed to read transcript: ${e.message}"
                _rankingInProgress.value = false
                return@launch
            }
            val parsedLocal = PromptParser.parseLocal(promptText, defaultClipCount)
                .copy(numClips = defaultClipCount, aspectRatio = aspectRatio)
            val runDir = Phase2PipelineRunner.getRunDir(getApplication(), runId)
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
                context = getApplication(),
                sourceVideoFile = sourceFile,
                onProgress = { msg -> _rankingStatus.value = msg }
            )
            val ranked = rankRes.getOrElse { err ->
                _rankingStatus.value = err.message ?: "Ranking failed."
                _rankingInProgress.value = false
                return@launch
            }

            val savedEntities = HighlightRanker.toClipEntities(runId, ranked).map { entity ->
                val id = app.database.clipDao().upsertClip(entity)
                entity.copy(id = id)
            }
            _rankingInProgress.value = false

            // Step 3: Auto-render clips with selected aspect ratio & user's chosen look
            var renderedCount = 0
            if (sourceFile != null) {
                val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
                val activeProfile = channelProfiles.value.firstOrNull { it.id == settings.value.activeProfileId }
                val defaultPreset = activeProfile?.defaultCaptionPreset ?: "bold"
                val defaultCorner = activeProfile?.logoCorner ?: "top_right"

                for (clip in savedEntities) {
                    if (pipelineStopped) break
                    _renderingClipId.value = clip.id
                    _rankingStatus.value = "Step 4/4: Rendering clip ${clip.rank}/${savedEntities.size} ($aspectRatio)..."
                    val opts = (defaultEditOptions ?: com.example.data.model.ClipEditOptions(
                        captionPreset = defaultPreset,
                        aspectRatio = aspectRatio,
                        logoCorner = defaultCorner,
                        cutPauses = true,
                        punchIns = true,
                        showEmojis = true,
                        addSfx = true,
                        useCustomSfxAuto = true,
                        musicLevel = "medium"
                    )).copy(
                        aspectRatio = aspectRatio,
                        logoCorner = defaultCorner
                    )
                    com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, clip.id, opts)
                    val renderRes = ClipRenderer.renderClip(
                        context = getApplication(),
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
                            words = transcript.words,
                            layoutMode = clip.layout,
                            encoderMode = settings.value.videoEncoder,
                            editOptions = opts
                        ),
                        selfTest = selfTestReport.value
                    ) { pct, msg ->
                        _renderMessage.value = "$msg ($pct%)"
                    }
                    renderRes.onSuccess { outcome ->
                        app.database.clipDao().upsertClip(
                            clip.copy(
                                filePath = outcome.outputFile.absolutePath,
                                layout = outcome.layoutUsed
                            )
                        )
                        renderedCount++
                    }
                }
                _renderingClipId.value = null
            }

            _rankingStatus.value = "Done! $renderedCount/${savedEntities.size} Short(s) ready in Your Clips."
            onComplete(renderedCount)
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
        }
        pipelineJob?.cancel()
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
            _rankingInProgress.value = true
            _rankingStatus.value = "Starting ranking..."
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
            } catch (e: Exception) {
                _rankingStatus.value = "Failed to read transcript: ${e.message}"
                _rankingInProgress.value = false
                return@launch
            }
            val runDir = Phase2PipelineRunner.getRunDir(getApplication(), ui.runId)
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
                context = getApplication(),
                sourceVideoFile = sourceFile,
                onProgress = { msg -> _rankingStatus.value = msg }
            )
            result.onSuccess { ranked ->
                val entities = HighlightRanker.toClipEntities(ui.runId, ranked)
                entities.forEach { entity ->
                    app.database.clipDao().upsertClip(entity)
                }
                _rankingStatus.value = "Ranked ${ranked.size} highlight(s)! Open Your Clips tab."
                onDone(ranked.size)
            }.onFailure { err ->
                _rankingStatus.value = err.message ?: "Ranking failed."
            }
            _rankingInProgress.value = false
        }
    }

    // Phase 4 & 5 state
    private val _renderingClipId = MutableStateFlow<Long?>(null)
    val renderingClipId: StateFlow<Long?> = _renderingClipId.asStateFlow()

    private val _renderMessage = MutableStateFlow<String?>(null)
    val renderMessage: StateFlow<String?> = _renderMessage.asStateFlow()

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
            val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
            val bRollDir = File(runDir, "broll")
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
            _renderingClipId.value = clip.id
            _renderMessage.value = "Preparing render..."
            val runDir = Phase2PipelineRunner.getRunDir(getApplication(), clip.runId)
            val sourceFile = runDir.listFiles()
                ?.firstOrNull {
                    it.isFile && it.name.startsWith("source.") &&
                        it.extension.lowercase() in setOf("mp4", "mkv", "webm", "mov")
                }
            if (sourceFile == null) {
                _renderMessage.value = "Source video not found in run folder."
                _renderingClipId.value = null
                return@launch
            }
            val transcriptFile = File(runDir, "transcript.json")
            val words = if (transcriptFile.exists()) {
                try {
                    TranscriptJsonCodec.fromJson(transcriptFile.readText()).words
                } catch (_: Exception) {
                    emptyList()
                }
            } else emptyList()

            val clipsOutDir = File(runDir, "clips").apply { mkdirs() }
            val opts = editOptionsOverride ?: com.example.data.model.ClipEditOptions.loadForClip(clipsOutDir, clip.id)
                .copy(captionPreset = captionPreset, aspectRatio = aspectRatio)
            com.example.data.model.ClipEditOptions.saveForClip(clipsOutDir, clip.id, opts)

            val result = ClipRenderer.renderClip(
                context = getApplication(),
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
                    editOptions = opts
                ),
                selfTest = selfTestReport.value
            ) { pct, msg ->
                _renderMessage.value = "$msg ($pct%)"
            }

            result.onSuccess { outcome ->
                app.database.clipDao().upsertClip(
                    clip.copy(
                        filePath = outcome.outputFile.absolutePath,
                        layout = outcome.layoutUsed
                    )
                )
                val extrasNote = if (outcome.appliedExtras.isNotEmpty()) {
                    " • ${outcome.appliedExtras.joinToString(", ")}"
                } else ""
                _renderMessage.value = if (outcome.captionsBurned) {
                    "Rendered with captions (${outcome.encoderUsed})$extrasNote."
                } else {
                    "Rendered (${outcome.encoderUsed}; captions skipped)$extrasNote."
                }
            }.onFailure { err ->
                _renderMessage.value = err.message ?: "Render failed."
            }
            _renderingClipId.value = null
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

    fun deleteClip(clip: ClipEntity) {
        viewModelScope.launch {
            if (clip.filePath.isNotBlank()) {
                try { File(clip.filePath).delete() } catch (_: Exception) {}
            }
            app.database.clipDao().deleteClip(clip)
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
        groqKey: String,
        ollamaUrl: String?
    ) {
        viewModelScope.launch {
            settingsRepo.completeFirstRun(provider, primaryKey, groqKey, ollamaUrl)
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
            _keyTestResults.update { it - provider }
        }
    }

    fun saveSpareGeminiKeys(rawLines: String) {
        viewModelScope.launch { settingsRepo.saveSpareGeminiKeys(rawLines) }
    }

    fun saveSpareGroqKeys(rawLines: String) {
        viewModelScope.launch { settingsRepo.saveSpareGroqKeys(rawLines) }
    }

    fun savePexelsKey(key: String) {
        viewModelScope.launch { settingsRepo.savePexelsKey(key) }
    }

    fun savePixabayKey(key: String) {
        viewModelScope.launch { settingsRepo.savePixabayKey(key) }
    }

    fun saveModelId(provider: AiProvider, modelId: String) {
        viewModelScope.launch { settingsRepo.saveModelId(provider, modelId) }
    }

    fun saveOllamaBaseUrl(url: String) {
        viewModelScope.launch { settingsRepo.saveOllamaBaseUrl(url) }
    }

    fun setTranscriptionEngine(engine: TranscriptionEngine) {
        viewModelScope.launch { settingsRepo.saveTranscriptionEngine(engine) }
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
                apiKey = keyToUse,
                ollamaBaseUrl = currentSettings.ollamaBaseUrl
            )
            _keyTestResults.update { it + (provider to result) }
        }
    }

    fun clearSpaceEstimateBytes(): Long {
        val ctx = getApplication<Application>()
        val cacheBytes = dirSize(ctx.cacheDir)
        val tempDir = ctx.getExternalFilesDir("sources")
        return cacheBytes + (tempDir?.let { dirSize(it) } ?: 0L)
    }

    fun clearTemporarySpace(onDone: (String) -> Unit) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val before = clearSpaceEstimateBytes()
            ctx.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
            ctx.getExternalFilesDir("sources")?.listFiles()?.forEach { it.deleteRecursively() }
            val freedMb = (before / (1024.0 * 1024.0))
            onDone(String.format("Cleared %.1f MB of cached/source files.", freedMb))
        }
    }

    private fun dirSize(dir: java.io.File): Long {
        var total = 0L
        dir.walkTopDown().forEach { f ->
            if (f.isFile) total += f.length()
        }
        return total
    }
}
