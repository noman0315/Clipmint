package com.example.core.media

import android.util.Base64
import kotlinx.coroutines.Dispatchers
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
 * Note: Word timing is estimated from segment durations and is less accurate than Groq Whisper.
 */
object GeminiAudioTranscriber {
    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    suspend fun transcribeChunk(
        apiKey: String,
        modelId: String,
        audioFile: File,
        languageCode: String,
        offsetSeconds: Double
    ): Result<TranscriptChunkResult> = withContext(Dispatchers.IO) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Gemini API key is required."))
        }
        if (audioFile.length() > 14L * 1024L * 1024L) {
            return@withContext Result.failure(
                IllegalArgumentException("Chunk too large for Gemini inline audio (>14 MB). Use Groq Whisper or shorter chunks.")
            )
        }
        try {
            val base64Audio = Base64.encodeToString(audioFile.readBytes(), Base64.NO_WRAP)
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

            val url = "https://generativelanguage.googleapis.com/v1beta/models/${modelId.ifBlank { "gemini-3.5-flash" }}:generateContent?key=$trimmed"
            val req = Request.Builder()
                .url(url)
                .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return@withContext Result.failure(
                        IllegalStateException("Gemini audio error HTTP ${resp.code}.")
                    )
                }
                val outer = JSONObject(raw)
                val textPayload = outer.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    .orEmpty()
                    .replace("```json", "")
                    .replace("```", "")
                    .trim()

                val parsed = JSONObject(textPayload)
                val segs = mutableListOf<TranscriptSegment>()
                val words = mutableListOf<TranscriptWord>()
                val arr = parsed.optJSONArray("segments")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optJSONObject(i) ?: continue
                        val start = s.optDouble("start", 0.0) + offsetSeconds
                        val end = s.optDouble("end", start + 1.0) + offsetSeconds
                        val text = s.optString("text", "").trim()
                        if (text.isBlank()) continue
                        segs.add(TranscriptSegment(text, start, end))
                        val tokens = text.split(Regex("\\s+")).filter { it.isNotBlank() }
                        val step = ((end - start).coerceAtLeast(0.2)) / tokens.size.coerceAtLeast(1)
                        tokens.forEachIndexed { idx, token ->
                            words.add(
                                TranscriptWord(
                                    word = token,
                                    start = start + idx * step,
                                    end = start + (idx + 1) * step
                                )
                            )
                        }
                    }
                }
                Result.success(
                    TranscriptChunkResult(
                        language = parsed.optString("language", languageCode),
                        text = segs.joinToString(" ") { it.text },
                        segments = segs,
                        words = words
                    )
                )
            }
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Gemini audio transcription failed: ${e.message?.take(140)}"))
        }
    }
}
