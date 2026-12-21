package com.example.core.media

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.example.data.local.ClipRunDao
import com.example.data.local.ClipRunEntity
import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import com.example.data.model.PipelineProgressUi
import com.example.data.model.SpokenLanguage
import com.example.data.model.TranscriptJsonCodec
import com.example.data.model.TranscriptionEngine
import com.example.data.model.VideoQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Executes Phase 2 pipeline stages (Fetching -> Extracting Audio -> Transcribing)
 * with full disk + Room checkpoints so runs survive pauses, stops, and process death.
 */
object Phase2PipelineRunner {

    fun isMeteredNetwork(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        return !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun getRunDir(context: Context, runId: Long): File {
        val base = context.getExternalFilesDir("runs") ?: File(context.filesDir, "runs")
        return File(base, "run_$runId").apply { mkdirs() }
    }

    fun saveRunMeta(
        runDir: File,
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage
    ) {
        val json = JSONObject()
            .put("source", sourceInput)
            .put("isLocal", isLocalUri)
            .put("quality", quality.id)
            .put("language", language.code)
        File(runDir, "meta.json").writeText(json.toString())
    }

    suspend fun run(
        context: Context,
        runDao: ClipRunDao,
        runId: Long,
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage,
        settings: AppSettings,
        isStopped: () -> Boolean,
        customSrtUri: String? = null,
        keepForegroundAlive: Boolean = false,
        onUiUpdate: (PipelineProgressUi) -> Unit
    ) = withContext(Dispatchers.IO) {
        val startTimeMs = System.currentTimeMillis()
        val runDir = getRunDir(context, runId)
        val chunksDir = File(runDir, "chunks").apply { mkdirs() }
        val processId = "run_$runId"
        val logs = mutableListOf<String>()

        var currentTitle = "Processing video"
        var sourcePath: String? = null
        var liveChatPath: String? = null

        fun elapsedSec(): Long = ((System.currentTimeMillis() - startTimeMs) / 1000L).coerceAtLeast(0L)

        fun log(msg: String) {
            logs.add(msg)
            if (logs.size > 120) logs.removeAt(0)
        }

        suspend fun emit(
            stage: String,
            percent: Int,
            message: String,
            speed: String = "",
            error: String? = null,
            needsKey: AiProvider? = null,
            needsYouTubeSignIn: Boolean = false,
            completedChunks: Int = 0,
            totalChunks: Int = 0,
            transcriptPreview: String = "",
            transcriptWords: Int = 0,
            transcriptLang: String = "",
            transcriptPath: String? = null,
            isActive: Boolean = true
        ) {
            val safePct = percent.coerceIn(0, 100)
            onUiUpdate(
                PipelineProgressUi(
                    runId = runId,
                    title = currentTitle,
                    stage = stage,
                    percent = safePct,
                    speedLabel = speed,
                    elapsedSeconds = elapsedSec(),
                    message = message,
                    errorMessage = error,
                    needsNewKeyForProvider = needsKey,
                    needsYouTubeSignIn = needsYouTubeSignIn,
                    logs = logs.toList(),
                    transcriptPreview = transcriptPreview,
                    transcriptWordCount = transcriptWords,
                    transcriptLanguage = transcriptLang,
                    transcriptPath = transcriptPath,
                    sourcePath = sourcePath,
                    liveChatPath = liveChatPath,
                    completedChunks = completedChunks,
                    totalChunks = totalChunks,
                    isActive = isActive
                )
            )
            runDao.upsertRun(
                ClipRunEntity(
                    id = runId,
                    title = currentTitle,
                    sourceUri = sourceInput,
                    sourceIsUrl = !isLocalUri,
                    status = stage,
                    progressPercent = safePct,
                    stageMessage = message,
                    updatedAtMillis = System.currentTimeMillis(),
                    profileId = settings.activeProfileId
                )
            )
            if (isActive) {
                PipelineForegroundService.update(context, currentTitle, message, safePct)
            }
        }

        saveRunMeta(runDir, sourceInput, isLocalUri, quality, language)
        PipelineForegroundService.start(context, currentTitle, "Starting...")

        try {
            // 1. FETCHING
            log("Stage 1: Fetching source")
            emit("fetching", 5, if (isLocalUri) "Importing local video..." else "Downloading from YouTube...")

            val downloadResult = if (isLocalUri) {
                SourceDownloader.copyLocalVideo(
                    context = context,
                    uri = Uri.parse(sourceInput),
                    outputDir = runDir,
                    onLog = { log(it) }
                )
            } else {
                SourceDownloader.downloadVideo(
                    context = context,
                    url = sourceInput,
                    quality = quality,
                    outputDir = runDir,
                    processId = processId,
                    onLog = { log(it) },
                    onProgress = { pct, etaSec, line ->
                        val mappedPct = 5 + (pct * 0.35).toInt()
                        val etaText = if (etaSec > 0) "ETA ${etaSec}s" else ""
                        if (line.contains("MiB/s") || line.contains("KiB/s")) {
                            val speedMatch = Regex("""\d+(?:\.\d+)?[KM]iB/s""").find(line)?.value.orEmpty()
                            val combined = listOf(speedMatch, etaText).filter { it.isNotBlank() }.joinToString(" • ")
                            onUiUpdate(
                                PipelineProgressUi(
                                    runId = runId,
                                    title = currentTitle,
                                    stage = "fetching",
                                    percent = mappedPct,
                                    speedLabel = combined,
                                    elapsedSeconds = elapsedSec(),
                                    message = "Downloading ($pct%)...",
                                    logs = logs.toList(),
                                    isActive = true
                                )
                            )
                        }
                    }
                )
            }

            if (isStopped()) throw CancellationException("Stopped by user.")

            val downloaded = downloadResult.getOrElse { err ->
                val msg = err.message.orEmpty()
                val needsYtAuth = msg.contains("sign-in", ignoreCase = true) ||
                    msg.contains("bot check", ignoreCase = true) ||
                    msg.contains("cookies", ignoreCase = true)
                log("Fetch failed: $msg")
                emit(
                    stage = "failed",
                    percent = 10,
                    message = "Download failed",
                    error = msg,
                    needsYouTubeSignIn = needsYtAuth,
                    isActive = false
                )
                PipelineForegroundService.finish(context, "ClipMint failed", msg.ifBlank { "Download failed" })
                return@withContext
            }

            currentTitle = downloaded.title
            sourcePath = downloaded.videoFile.absolutePath
            liveChatPath = downloaded.liveChatFile?.absolutePath
            if (liveChatPath != null) log("Live chat replay saved.")

            // Optional fast path: user supplied matching .SRT / .VTT subtitles -> skip FFmpeg audio & Whisper!
            if (!customSrtUri.isNullOrBlank()) {
                log("Stage 2: Parsing attached .SRT / .VTT subtitle file (skipping Whisper)")
                emit("transcribing", 70, "Importing your .SRT / .VTT subtitles (skipping Whisper)...")
                val srtRes = SrtParser.readSubtitleFromUri(
                    context = context,
                    uri = Uri.parse(customSrtUri),
                    languageCode = language.code
                )
                val parsed = srtRes.getOrElse { err ->
                    val msg = err.message ?: "Invalid subtitle file."
                    log("Subtitle import failed: $msg")
                    emit("failed", 70, "Invalid .SRT / .VTT file", error = msg, isActive = false)
                    PipelineForegroundService.finish(context, "ClipMint failed", msg)
                    return@withContext
                }
                val videoDur = AudioProcessor.getMediaDurationSeconds(downloaded.videoFile)
                val subEnd = parsed.segments.lastOrNull()?.end ?: 0.0
                if (videoDur > 10.0 && subEnd > 0.0 && kotlin.math.abs(videoDur - subEnd) > videoDur * 0.65) {
                    log("Note: Subtitle ends at ${subEnd.toInt()}s while video is ${videoDur.toInt()}s.")
                }
                val finalTranscriptFile = File(runDir, "transcript.json")
                finalTranscriptFile.writeText(TranscriptJsonCodec.toJson(parsed))
                log("Imported ${parsed.segments.size} cue(s) / ${parsed.words.size} word(s) from subtitle file.")
                emit(
                    stage = "done",
                    percent = 100,
                    message = "Ready from .SRT (${parsed.words.size} words • skipped Whisper)",
                    transcriptPreview = parsed.text.take(600),
                    transcriptWords = parsed.words.size,
                    transcriptLang = parsed.language,
                    transcriptPath = finalTranscriptFile.absolutePath,
                    isActive = false
                )
                if (keepForegroundAlive) {
                    PipelineForegroundService.update(context, "ClipMint • Ranking next", "$currentTitle (${parsed.words.size} words)", 100)
                } else {
                    PipelineForegroundService.finish(
                        context,
                        "ClipMint subtitles imported",
                        "$currentTitle (${parsed.words.size} words)"
                    )
                }
                return@withContext
            }

            // 2. EXTRACTING AUDIO
            val audioFile = File(runDir, "audio.flac")
            log("Stage 2: Extracting audio")
            emit("extracting_audio", 42, "Extracting mono 16 kHz FLAC audio...")

            val audioRes = AudioProcessor.extractAudioFlac(
                context = context,
                videoFile = downloaded.videoFile,
                outputAudioFile = audioFile,
                processId = "${processId}_audio",
                onProgress = { pct ->
                    val mapped = 42 + (pct * 0.13).toInt()
                    onUiUpdate(
                        PipelineProgressUi(
                            runId = runId,
                            title = currentTitle,
                            stage = "extracting_audio",
                            percent = mapped,
                            elapsedSeconds = elapsedSec(),
                            message = "Extracting audio ($pct%)...",
                            logs = logs.toList(),
                            sourcePath = sourcePath,
                            liveChatPath = liveChatPath,
                            isActive = true
                        )
                    )
                },
                onLog = { log(it) }
            )

            if (isStopped()) throw CancellationException("Stopped by user.")

            audioRes.getOrElse { err ->
                log("Audio extraction failed: ${err.message}")
                emit("failed", 45, "Audio extraction failed", error = err.message, isActive = false)
                PipelineForegroundService.finish(context, "ClipMint failed", err.message ?: "Audio error")
                return@withContext
            }

            // 3. CHUNK & TRANSCRIBE (smaller 3-min chunks for fast mobile uploads & progress!)
            val chunkSeconds = 180.0
            val chunksRes = AudioProcessor.splitIntoChunks(
                context = context,
                audioFile = audioFile,
                chunksDir = chunksDir,
                chunkSeconds = chunkSeconds,
                overlapSeconds = 4.0,
                processId = "${processId}_split",
                onLog = { log(it) }
            )
            val chunks = chunksRes.getOrElse { err ->
                log("Chunking failed: ${err.message}")
                emit("failed", 55, "Audio chunking failed", error = err.message, isActive = false)
                PipelineForegroundService.finish(context, "ClipMint failed", err.message ?: "Chunk error")
                return@withContext
            }

            log("Transcribing ${chunks.size} chunk(s) with ${settings.transcriptionEngine.label}")
            val completedChunkResults = mutableListOf<TranscriptChunkResult>()

            for ((idx, chunk) in chunks.withIndex()) {
                if (isStopped()) throw CancellationException("Stopped by user.")
                val savedJson = File(chunksDir, String.format("chunk_%03d.json", chunk.index))
                if (savedJson.exists() && savedJson.length() > 10L) {
                    log("Reusing saved transcript chunk ${idx + 1}/${chunks.size}")
                    completedChunkResults.add(TranscriptJsonCodec.fromJson(savedJson.readText()))
                    val pct = 58 + (((idx + 1).toDouble() / chunks.size) * 40).toInt()
                    emit("transcribing", pct, "Resumed chunk ${idx + 1}/${chunks.size}", completedChunks = idx + 1, totalChunks = chunks.size)
                    continue
                }

                val pctStart = 58 + ((idx.toDouble() / chunks.size) * 40).toInt()
                emit(
                    "transcribing",
                    pctStart,
                    "Transcribing chunk ${idx + 1}/${chunks.size}...",
                    completedChunks = idx,
                    totalChunks = chunks.size
                )

                fun postChunkStatus(statusMsg: String) {
                    log(statusMsg)
                    onUiUpdate(
                        PipelineProgressUi(
                            runId = runId,
                            title = currentTitle,
                            stage = "transcribing",
                            percent = pctStart,
                            elapsedSeconds = elapsedSec(),
                            message = "Chunk ${idx + 1}/${chunks.size}: $statusMsg",
                            logs = logs.toList(),
                            sourcePath = sourcePath,
                            liveChatPath = liveChatPath,
                            completedChunks = idx,
                            totalChunks = chunks.size,
                            isActive = true
                        )
                    )
                }

                suspend fun tryGeminiKeys(geminiKeys: List<String>, fallbackReason: String? = null): Result<TranscriptChunkResult> {
                    if (geminiKeys.isEmpty()) {
                        return Result.failure(IllegalStateException("No Gemini API key configured."))
                    }
                    var lastErr: Throwable? = null
                    for ((gIdx, gKey) in geminiKeys.withIndex()) {
                        if (isStopped()) throw CancellationException("Stopped by user.")
                        val prefix = if (fallbackReason != null) "$fallbackReason — " else ""
                        postChunkStatus("${prefix}Using Gemini Audio (key #${gIdx + 1}/${geminiKeys.size})...")
                        val res = GeminiAudioTranscriber.transcribeChunk(
                            apiKey = gKey,
                            modelId = settings.modelFor(AiProvider.GEMINI),
                            audioFile = chunk.file,
                            languageCode = language.code,
                            offsetSeconds = chunk.startSeconds,
                            onStatus = { statusMsg -> postChunkStatus(statusMsg) }
                        )
                        if (res.isSuccess) return res
                        lastErr = res.exceptionOrNull()
                        log("Gemini Audio key #${gIdx + 1} failed: ${lastErr?.message}")
                        if (gIdx < geminiKeys.lastIndex) {
                            postChunkStatus("Gemini key #${gIdx + 1} failed — trying spare Gemini key #${gIdx + 2}...")
                        }
                    }
                    return Result.failure(lastErr ?: IllegalStateException("All Gemini keys failed."))
                }

                val result = when (settings.transcriptionEngine) {
                    TranscriptionEngine.GROQ_WHISPER -> {
                        val groqKeys = settings.allGroqKeys()
                        val geminiKeys = settings.allGeminiKeys()
                        var groqResult: Result<TranscriptChunkResult>? = null
                        var lastGroqErr: Throwable? = null

                        if (groqKeys.isEmpty()) {
                            lastGroqErr = IllegalStateException("No Groq API key configured.")
                        } else {
                            for ((kIdx, gKey) in groqKeys.withIndex()) {
                                if (isStopped()) throw CancellationException("Stopped by user.")
                                if (groqKeys.size > 1) {
                                    postChunkStatus("Groq Whisper key #${kIdx + 1}/${groqKeys.size}...")
                                }
                                val res = WhisperTranscriber.transcribeChunk(
                                    apiKey = gKey,
                                    audioFile = chunk.file,
                                    languageCode = language.code,
                                    offsetSeconds = chunk.startSeconds,
                                    onStatus = { statusMsg -> postChunkStatus(statusMsg) }
                                )
                                if (res.isSuccess) {
                                    groqResult = res
                                    break
                                }
                                lastGroqErr = res.exceptionOrNull()
                                log("Groq key #${kIdx + 1} failed: ${lastGroqErr?.message}")
                                if (kIdx < groqKeys.lastIndex) {
                                    postChunkStatus("Groq key #${kIdx + 1} failed — trying spare Groq key #${kIdx + 2}...")
                                }
                            }
                        }

                        if (groqResult != null) {
                            groqResult
                        } else if (geminiKeys.isNotEmpty()) {
                            tryGeminiKeys(
                                geminiKeys = geminiKeys,
                                fallbackReason = "All Groq keys limited"
                            )
                        } else {
                            Result.failure(lastGroqErr ?: IllegalStateException("Transcription failed."))
                        }
                    }
                    TranscriptionEngine.GEMINI_AUDIO -> {
                        tryGeminiKeys(settings.allGeminiKeys())
                    }
                }

                val chunkTranscript = result.getOrElse { err ->
                    val msg = err.message ?: "Transcription failed."
                    val needsProvider = when {
                        msg.contains("401") || msg.contains("403") || msg.contains("429") || msg.contains("key is required", true) ->
                            if (settings.transcriptionEngine == TranscriptionEngine.GROQ_WHISPER) AiProvider.GROQ else AiProvider.GEMINI
                        else -> null
                    }
                    log("Chunk ${idx + 1} failed: $msg")
                    emit(
                        stage = "failed",
                        percent = pctStart,
                        message = "Transcription failed on chunk ${idx + 1}/${chunks.size}",
                        error = msg,
                        needsKey = needsProvider,
                        completedChunks = idx,
                        totalChunks = chunks.size,
                        isActive = false
                    )
                    PipelineForegroundService.finish(context, "ClipMint failed", msg)
                    return@withContext
                }

                savedJson.writeText(TranscriptJsonCodec.toJson(chunkTranscript))
                completedChunkResults.add(chunkTranscript)
                log("Saved chunk ${idx + 1}/${chunks.size} (${chunkTranscript.words.size} words)")
            }

            val merged = WhisperTranscriber.mergeChunks(completedChunkResults)
            if (merged.text.isBlank()) {
                log("Warning: No speech found in audio.")
                emit(
                    stage = "failed",
                    percent = 100,
                    message = "No speech detected in this video.",
                    error = "Try a different spoken language or verify the video has audible speech.",
                    completedChunks = chunks.size,
                    totalChunks = chunks.size,
                    isActive = false
                )
                PipelineForegroundService.finish(context, "ClipMint", "No speech detected.")
                return@withContext
            }

            val finalTranscriptFile = File(runDir, "transcript.json")
            finalTranscriptFile.writeText(TranscriptJsonCodec.toJson(merged))
            log("Transcript complete: ${merged.words.size} words, lang=${merged.language}")

            emit(
                stage = "done",
                percent = 100,
                message = "Ready for ranking (${merged.words.size} words transcribed)",
                completedChunks = chunks.size,
                totalChunks = chunks.size,
                transcriptPreview = merged.text.take(600),
                transcriptWords = merged.words.size,
                transcriptLang = merged.language,
                transcriptPath = finalTranscriptFile.absolutePath,
                isActive = false
            )
            if (keepForegroundAlive) {
                PipelineForegroundService.update(context, "ClipMint • Ranking next", "$currentTitle (${merged.words.size} words)", 100)
            } else {
                PipelineForegroundService.finish(
                    context,
                    "ClipMint transcript ready",
                    "$currentTitle (${merged.words.size} words)"
                )
            }
        } catch (_: CancellationException) {
            log("Run paused/stopped. Completed checkpoints were kept.")
            emit(
                stage = "stopped",
                percent = 0,
                message = "Stopped. Resume anytime without repeating completed chunks.",
                isActive = false
            )
            PipelineForegroundService.stop(context)
        } catch (t: Throwable) {
            log("Unexpected error (${t.javaClass.simpleName}): ${t.message}")
            emit(
                stage = "failed",
                percent = 0,
                message = "Pipeline error",
                error = t.message ?: "Unknown error (${t.javaClass.simpleName})",
                isActive = false
            )
            PipelineForegroundService.finish(context, "ClipMint failed", t.message ?: "Pipeline error")
        }
    }
}
