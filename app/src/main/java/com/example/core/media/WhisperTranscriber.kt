package com.example.core.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

data class TranscriptWord(
    val word: String,
    val start: Double,
    val end: Double
)

data class TranscriptSegment(
    val text: String,
    val start: Double,
    val end: Double
)

data class TranscriptChunkResult(
    val language: String,
    val text: String,
    val segments: List<TranscriptSegment>,
    val words: List<TranscriptWord>
)

sealed interface WhisperTestResult {
    data object Testing : WhisperTestResult
    data class Ready(val message: String, val model: String) : WhisperTestResult
    data class Error(val message: String) : WhisperTestResult
}

/**
 * Real Groq Whisper API client (`whisper-large-v3-turbo` for English,
 * `whisper-large-v3` for non-English) using `verbose_json` with word and
 * segment timestamps, exponential backoff for HTTP 429/5xx, and chunk merging.
 * Never logs API keys.
 */
object WhisperTranscriber {
    private const val GROQ_MODELS_URL = "https://api.groq.com/openai/v1/models"
    private const val GROQ_TRANSCRIBE_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
    const val MODEL_TURBO = "whisper-large-v3-turbo"
    const val MODEL_MULTILINGUAL = "whisper-large-v3"

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(75, TimeUnit.SECONDS)
        .build()

    fun pickModel(languageCode: String): String {
        val code = languageCode.trim().lowercase()
        return if (code == "en" || code.isEmpty()) MODEL_TURBO else MODEL_MULTILINGUAL
    }

    /**
     * Checks that the Groq API key is valid and has access to Whisper models
     * without uploading any audio.
     */
    suspend fun verifyGroqWhisperAccess(apiKey: String): WhisperTestResult =
        withContext(Dispatchers.IO) {
            val trimmed = apiKey.trim().trim('"', '\'').replace(Regex("[^\\x21-\\x7E]"), "")
            if (trimmed.isEmpty()) {
                return@withContext WhisperTestResult.Error(
                    "Groq API key is missing. Add your gsk_... key in Settings to use Whisper."
                )
            }
            if (!trimmed.startsWith("gsk_")) {
                return@withContext WhisperTestResult.Error(
                    "Groq keys start with 'gsk_'. Check that you pasted the right key."
                )
            }
            try {
                val req = Request.Builder()
                    .url(GROQ_MODELS_URL)
                    .header("Authorization", "Bearer $trimmed")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val msg = when (resp.code) {
                            401, 403 -> "Groq rejected the API key (HTTP ${resp.code}). Generate a new key at console.groq.com/keys."
                            429 -> "Groq rate limit reached (HTTP 429). Wait a moment and retry."
                            else -> "Groq returned HTTP ${resp.code}."
                        }
                        return@withContext WhisperTestResult.Error(msg)
                    }
                    val root = JSONObject(body)
                    val data = root.optJSONArray("data")
                    val whisperModels = buildList {
                        if (data != null) {
                            for (i in 0 until data.length()) {
                                val id = data.optJSONObject(i)?.optString("id").orEmpty()
                                if (id.contains("whisper", ignoreCase = true)) add(id)
                            }
                        }
                    }
                    when {
                        whisperModels.contains(MODEL_TURBO) -> WhisperTestResult.Ready(
                            "Groq Whisper ready ($MODEL_TURBO & ${if (whisperModels.contains(MODEL_MULTILINGUAL)) MODEL_MULTILINGUAL else "available"}).",
                            MODEL_TURBO
                        )
                        whisperModels.isNotEmpty() -> WhisperTestResult.Ready(
                            "Groq Whisper ready (${whisperModels.first()}).",
                            whisperModels.first()
                        )
                        else -> WhisperTestResult.Error(
                            "Connected to Groq, but no Whisper model was listed for this account."
                        )
                    }
                }
            } catch (e: Exception) {
                WhisperTestResult.Error(
                    "Network error reaching Groq Whisper: ${e.message?.take(120) ?: "unknown error"}"
                )
            }
        }

    /**
     * Transcribes one audio chunk (e.g. mono 16 kHz FLAC) with fast timeouts,
     * capped Retry-After handling, and live status callbacks so it never appears stuck.
     */
    suspend fun transcribeChunk(
        apiKey: String,
        audioFile: File,
        languageCode: String = "en",
        offsetSeconds: Double = 0.0,
        maxRetries: Int = 2,
        onStatus: ((String) -> Unit)? = null
    ): Result<TranscriptChunkResult> = withContext(Dispatchers.IO) {
        val trimmed = apiKey.trim().trim('"', '\'').replace(Regex("[^\\x21-\\x7E]"), "")
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Groq API key is required for Whisper."))
        }
        if (!audioFile.exists() || audioFile.length() == 0L) {
            return@withContext Result.failure(IllegalArgumentException("Audio chunk file is missing or empty."))
        }
        val maxBytes = 24L * 1024L * 1024L
        if (audioFile.length() > maxBytes) {
            return@withContext Result.failure(
                IllegalArgumentException("Audio chunk is too large (${audioFile.length() / (1024 * 1024)} MB). Split into shorter chunks (<24 MB).")
            )
        }

        val sizeLabel = String.format(java.util.Locale.US, "%.1f MB", audioFile.length() / (1024.0 * 1024.0))
        val model = pickModel(languageCode)
        val mime = when (audioFile.extension.lowercase()) {
            "flac" -> "audio/flac"
            "m4a" -> "audio/mp4"
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            else -> "application/octet-stream"
        }.toMediaType()

        var attempt = 0
        var backoffMs = 2500L
        while (attempt < maxRetries) {
            attempt++
            onStatus?.invoke("Uploading $sizeLabel to Groq Whisper ($model, try $attempt/$maxRetries)...")
            try {
                val formBuilder = MultipartBody.Builder()
                    .setType(MultipartBody.FORM)
                    .addFormDataPart("file", audioFile.name, audioFile.asRequestBody(mime))
                    .addFormDataPart("model", model)
                    .addFormDataPart("response_format", "verbose_json")
                    .addFormDataPart("timestamp_granularities[]", "word")
                    .addFormDataPart("timestamp_granularities[]", "segment")

                val lang = languageCode.trim().lowercase().substringBefore('-').substringBefore('_')
                if (lang.matches(Regex("^[a-z]{2}$"))) {
                    formBuilder.addFormDataPart("language", lang)
                }

                val request = Request.Builder()
                    .url(GROQ_TRANSCRIBE_URL)
                    .header("Authorization", "Bearer $trimmed")
                    .post(formBuilder.build())
                    .build()

                client.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (response.isSuccessful) {
                        return@withContext Result.success(parseVerboseJson(body, offsetSeconds))
                    }
                    val retryAfterSec = response.header("Retry-After")?.toLongOrNull()
                    if (response.code == 429 && retryAfterSec != null && retryAfterSec > 15L) {
                        return@withContext Result.failure(
                            IllegalStateException(
                                "Groq Whisper rate limit: wait ${retryAfterSec}s before retrying (or switch to Gemini Audio in Settings)."
                            )
                        )
                    }
                    val retryable = response.code == 429 || response.code >= 500
                    if (retryable && attempt < maxRetries) {
                        val waitMs = (retryAfterSec?.times(1000L) ?: backoffMs).coerceIn(1000L, 15_000L)
                        onStatus?.invoke("Groq HTTP ${response.code} — retrying in ${waitMs / 1000}s...")
                        delay(waitMs)
                        backoffMs *= 2
                        return@use
                    }
                    val errDetail = try {
                        JSONObject(body).optJSONObject("error")?.optString("message").orEmpty()
                    } catch (_: Exception) {
                        ""
                    }
                    val friendly = when (response.code) {
                        400 -> "Groq Whisper bad request (HTTP 400)${if (errDetail.isNotBlank()) ": $errDetail" else " — check audio format/language."}"
                        401, 403 -> "Whisper auth failed (HTTP ${response.code}). Check your Groq key."
                        413 -> "Audio chunk exceeded upload size limit (HTTP 413)."
                        429 -> "Groq Whisper rate limit exceeded (HTTP 429). Wait a moment or switch to Gemini Audio."
                        500, 502, 503, 504 -> "Groq Whisper server overloaded (HTTP ${response.code}). Retrying or falling back."
                        else -> "Whisper error HTTP ${response.code}${if (errDetail.isNotBlank()) ": $errDetail" else ""}"
                    }
                    return@withContext Result.failure(IllegalStateException(friendly))
                }
            } catch (e: Exception) {
                val reason = e.message?.take(120) ?: e.javaClass.simpleName
                if (attempt >= maxRetries) {
                    return@withContext Result.failure(
                        IllegalStateException(
                            "Groq Whisper timed out or failed ($reason). Check internet or switch to Gemini Audio in Settings."
                        )
                    )
                }
                onStatus?.invoke("Network stall ($reason) — retrying in ${backoffMs / 1000}s...")
                delay(backoffMs)
                backoffMs *= 2
            }
        }
        Result.failure(IllegalStateException("Whisper request timed out after $maxRetries tries."))
    }

    /**
     * Merges overlapping transcript chunks and deduplicates words whose start times
     * overlap the previous chunk's tail.
     */
    fun mergeChunks(chunks: List<TranscriptChunkResult>): TranscriptChunkResult {
        if (chunks.isEmpty()) return TranscriptChunkResult("en", "", emptyList(), emptyList())
        val mergedWords = mutableListOf<TranscriptWord>()
        val mergedSegments = mutableListOf<TranscriptSegment>()
        for (chunk in chunks) {
            val lastWordEnd = mergedWords.lastOrNull()?.end ?: -1.0
            for (w in chunk.words) {
                val isDuplicate = lastWordEnd >= 0.0 &&
                    w.start < lastWordEnd - 0.15 &&
                    mergedWords.takeLast(6).any {
                        it.word.equals(w.word, ignoreCase = true) && kotlin.math.abs(it.start - w.start) < 0.6
                    }
                if (!isDuplicate) mergedWords.add(w)
            }
            val lastSegEnd = mergedSegments.lastOrNull()?.end ?: -1.0
            for (s in chunk.segments) {
                if (s.end > lastSegEnd + 0.1) mergedSegments.add(s)
            }
        }
        val combinedText = mergedWords.joinToString(" ") { it.word }.ifBlank {
            mergedSegments.joinToString(" ") { it.text.trim() }
        }
        return TranscriptChunkResult(
            language = chunks.first().language,
            text = combinedText,
            segments = mergedSegments,
            words = mergedWords
        )
    }

    private fun parseVerboseJson(body: String, offsetSeconds: Double): TranscriptChunkResult {
        val root = JSONObject(body)
        val lang = root.optString("language", "en")
        val text = root.optString("text", "")

        val words = mutableListOf<TranscriptWord>()
        val wordsArr = root.optJSONArray("words")
        if (wordsArr != null) {
            for (i in 0 until wordsArr.length()) {
                val obj = wordsArr.optJSONObject(i) ?: continue
                val w = obj.optString("word").trim()
                if (w.isEmpty()) continue
                words.add(
                    TranscriptWord(
                        word = w,
                        start = obj.optDouble("start", 0.0) + offsetSeconds,
                        end = obj.optDouble("end", 0.0) + offsetSeconds
                    )
                )
            }
        }

        val segments = mutableListOf<TranscriptSegment>()
        val segArr = root.optJSONArray("segments")
        if (segArr != null) {
            for (i in 0 until segArr.length()) {
                val obj = segArr.optJSONObject(i) ?: continue
                val t = obj.optString("text").trim()
                if (t.isEmpty()) continue
                segments.add(
                    TranscriptSegment(
                        text = t,
                        start = obj.optDouble("start", 0.0) + offsetSeconds,
                        end = obj.optDouble("end", 0.0) + offsetSeconds
                    )
                )
            }
        }

        return TranscriptChunkResult(lang, text, segments, words)
    }
}
