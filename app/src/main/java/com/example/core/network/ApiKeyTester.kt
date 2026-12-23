package com.example.core.network

import com.example.data.model.AiProvider
import com.example.data.model.KeyTestResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Tests user-supplied API keys directly against provider model listing endpoints
 * and returns available model IDs. Never logs or prints API keys.
 */
object ApiKeyTester {
    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun testKey(
        provider: AiProvider,
        apiKey: String,
        ollamaBaseUrl: String
    ): KeyTestResult = withContext(Dispatchers.IO) {
        val trimmedKey = LlmClient.sanitizeToken(apiKey)
        if (provider.requiresKey && trimmedKey.isEmpty()) {
            return@withContext KeyTestResult.Invalid("Enter an API key first.")
        }

        try {
            val request = when (provider) {
                AiProvider.GEMINI -> Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models")
                    .header("x-goog-api-key", trimmedKey)
                    .get()
                    .build()

                AiProvider.GROQ -> Request.Builder()
                    .url("https://api.groq.com/openai/v1/models")
                    .header("Authorization", "Bearer $trimmedKey")
                    .get()
                    .build()

                AiProvider.OPENROUTER -> Request.Builder()
                    .url("https://openrouter.ai/api/v1/models")
                    .header("Authorization", "Bearer $trimmedKey")
                    .get()
                    .build()

                AiProvider.OPENAI -> Request.Builder()
                    .url("https://api.openai.com/v1/models")
                    .header("Authorization", "Bearer $trimmedKey")
                    .get()
                    .build()

                AiProvider.ANTHROPIC -> Request.Builder()
                    .url("https://api.anthropic.com/v1/models")
                    .header("x-api-key", trimmedKey)
                    .header("anthropic-version", "2023-06-01")
                    .get()
                    .build()

                AiProvider.OLLAMA -> {
                    val cleanBase = ollamaBaseUrl.trim().trimEnd('/')
                    if (!cleanBase.startsWith("http://") && !cleanBase.startsWith("https://")) {
                        return@withContext KeyTestResult.Invalid("Ollama URL must start with http:// or https://")
                    }
                    Request.Builder()
                        .url("$cleanBase/api/tags")
                        .get()
                        .build()
                }
            }

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = LlmClient.extractApiErrorMessage(body, trimmedKey)
                    val hint = when (response.code) {
                        400 -> "Bad request (HTTP 400)${if (detail.isNotBlank()) ": $detail" else " — check your key format."}"
                        401, 403 -> "Authentication rejected (HTTP ${response.code}). Check your key."
                        429 -> "Rate limit or quota reached (HTTP 429)."
                        503 -> "Server overloaded (HTTP 503). Retry in a moment."
                        else -> "Server returned HTTP ${response.code}${if (detail.isNotBlank()) ": $detail" else "."}"
                    }
                    return@withContext KeyTestResult.Invalid(hint)
                }
                val models = parseModels(provider, body)
                val countLabel = if (models.isNotEmpty()) " (${models.size} models found)" else ""
                KeyTestResult.Valid("${provider.displayName} connected$countLabel", models)
            }
        } catch (e: Exception) {
            KeyTestResult.Invalid("Connection failed: ${e.message?.take(120) ?: "unknown error"}")
        }
    }

    private fun parseModels(provider: AiProvider, body: String): List<String> = try {
        val root = JSONObject(body)
        when (provider) {
            AiProvider.GEMINI -> {
                val arr = root.optJSONArray("models") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val name = obj.optString("name").orEmpty().removePrefix("models/")
                        if (!LlmClient.isGeminiTextModel(name)) continue
                        val methods = obj.optJSONArray("supportedGenerationMethods")
                        val supportsGen = if (methods != null) {
                            (0 until methods.length()).any { methods.optString(it) == "generateContent" }
                        } else true
                        if (supportsGen) add(name)
                    }
                }.sortedWith(
                    compareByDescending<String> { it.contains("flash") && !it.contains("lite") }
                        .thenByDescending { it.contains("flash") }
                        .thenByDescending { it.contains("2.5") || it.contains("2.0") || it.contains("latest") }
                        .thenBy { it }
                ).take(20)
            }
            AiProvider.OLLAMA -> {
                val arr = root.optJSONArray("models") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                        if (name.isNotBlank()) add(name)
                    }
                }
            }
            AiProvider.GROQ -> {
                val arr = root.optJSONArray("data") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                        if (LlmClient.isGroqChatModel(id)) add(id)
                    }
                }.sortedWith(
                    compareByDescending<String> { it.contains("llama-3.3") || it.contains("gpt-oss") }
                        .thenByDescending { it.contains("llama-3.1") || it.contains("qwen") }
                        .thenBy { it }
                ).take(25)
            }
            else -> {
                val arr = root.optJSONArray("data") ?: return emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) add(id)
                    }
                }.sorted().take(60)
            }
        }
    } catch (_: Exception) {
        emptyList()
    }
}
