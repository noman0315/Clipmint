package com.example.core.media

import android.util.Base64
import com.example.core.network.LlmClient
import com.example.data.model.AiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Fallback audio transcription using Gemini inline audio input.
 * Supports automatic model fallback (503/429/404/400), Retry-After backoff,
 * `x-goog-api-key` header, thinking-part filtering, and real error messages.
 */
object GeminiAudioTranscriber {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(150, TimeUnit.SECONDS)
        .build()

    suspend fun transcribeChunk(
        apiKey: String,
        modelId: String,
        audioFile: File,
        languageCode: String,
        offsetSeconds: Double,
        onStatus: ((String) -> Unit)? = null
    ): Result<TranscriptChunkResult> = withContext(Dispatchers.IO) {
        val cleanKey = LlmClient.sanitizeToken(apiKey)
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key is required."))
        }
        if (audioFile.length() > 14L * 1024L * 1024L) {
            return@withContext Result.failure(
                IllegalArgumentException("Chunk too large for Gemini inline audio (>14 MB). Use Groq Whisper or shorter chunks.")
            )
        }
        val base64Audio = try {
            Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
        } catch (t: Throwable) {
            return@withContext Result.failure(
                IllegalStateException("Failed to read audio chunk: ${t.message ?: t.javaClass.simpleName}")
            )
        }

        val langHint = if (languageCode == "auto") "auto-detected" else languageCode
        val prompt = """
            Transcribe this audio accurately in language ($langHint).
            Respond ONLY with valid JSON (no markdown fences):
            {"language":"$languageCode","segments":[{"start":0.0,"end":4.5,"text":"exact spoken words"}]}
        """.trimIndent()

        val bodyJson = JSONObject().put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray()
                        .put(JSONObject().put("text", prompt))
                        .put(
                            JSONObject().put(
                                "inlineData",
                                JSONObject()
                                    .put("mimeType", "audio/flac")
                                    .put("data", base64Audio)
                            )
                        )
                )
            )
        )
        val payloadBytes = bodyJson.toString()
        val models = LlmClient.candidateModels(AiProvider.GEMINI, modelId)
        val errorLog = linkedSetOf<String>()

        for ((idx, model) in models.withIndex()) {
            if (idx > 0) {
                onStatus?.invoke("Gemini Audio switching to $model...")
            }
            var attempt = 0
            while (attempt < 2) {
                attempt++
                try {
                    val req = Request.Builder()
                        .url("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                        .header("x-goog-api-key", cleanKey)
                        .post(payloadBytes.toRequestBody("application/json".toMediaType()))
                        .build()

                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val detail = LlmClient.extractApiErrorMessage(raw)
                            val lower = detail.lowercase()
                            val msg = "Gemini Audio ($model): HTTP ${resp.code}" +
                                if (detail.isNotBlank()) " - $detail" else ""
                            if (errorLog.size < 3) errorLog.add(msg)

                            val isInvalidKey = resp.code in listOf(401, 403) ||
                                lower.contains("api key not valid") ||
                                lower.contains("api_key_invalid")
                            if (isInvalidKey) {
                                return@withContext Result.failure(IllegalStateException(msg))
                            }
                            if ((resp.code == 429 || resp.code >= 500) && attempt == 1 && idx == 0) {
                                val retryAfter = (resp.header("Retry-After")?.toLongOrNull() ?: 2L).coerceIn(1L, 6L)
                                onStatus?.invoke("Gemini HTTP ${resp.code} — retrying in ${retryAfter}s...")
                                delay(retryAfter * 1_000L)
                                return@use
                            }
                            // Move to next fallback model on 503/429/404/400
                            attempt = 2
                            return@use
                        }

                        val textPayload = LlmClient.extractGeminiText(raw)
                            .replace("```json", "")
                            .replace("```", "")
                            .trim()
                        if (textPayload.isBlank()) {
                            if (errorLog.size < 3) errorLog.add("Gemini Audio ($model): empty response")
                            attempt = 2
                            return@use
                        }

                        val parsed = JSONObject(textPayload)
                        val segs = mutableListOf<TranscriptSegment>()
                        val words = mutableListOf<TranscriptWord>()
                        val arr = parsed.optJSONArray("segments")
                        if (arr != null) {
                            for (i in 0 until arr.length()) {
                                val s = arr.optJSONObject(i) ?: continue
                                val start = s.optDouble("start", 0.0).takeIf { it.isFinite() }?.plus(offsetSeconds) ?: offsetSeconds
                                val end = s.optDouble("end", 1.0).takeIf { it.isFinite() }?.plus(offsetSeconds) ?: (start + 1.0)
                                val text = s.optString("text", "").trim()
                                if (text.isBlank()) continue
                                segs.add(TranscriptSegment(text, start, end))
                                val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
                                val step = ((end - start).coerceAtLeast(0.2)) / tokens.size.coerceAtLeast(1)
                                tokens.forEachIndexed { tIdx, token ->
                                    words.add(
                                        TranscriptWord(
                                            word = token,
                                            start = start + tIdx * step,
                                            end = start + (tIdx + 1) * step
                                        )
                                    )
                                }
                            }
                        }
                        return@withContext Result.success(
                            TranscriptChunkResult(
                                language = parsed.optString("language", languageCode),
                                text = segs.joinToString(" ") { it.text },
                                segments = segs,
                                words = words
                            )
                        )
                    }
                } catch (ce: kotlinx.coroutines.CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    val reason = e.message?.take(120) ?: e.javaClass.simpleName
                    if (errorLog.size < 3) errorLog.add("Gemini Audio ($model): $reason")
                    attempt = 2
                }
            }
        }
        Result.failure(
            IllegalStateException(
                errorLog.joinToString(" | ").ifBlank { "Gemini audio transcription failed." }
            )
        )
    }
}
