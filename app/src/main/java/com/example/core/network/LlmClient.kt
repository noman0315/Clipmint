package com.example.core.network

import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class LlmResponse(
    val text: String,
    val providerUsed: AiProvider,
    val modelUsed: String
)

/**
 * Multi-provider LLM client implementing the ClipMint fallback ladder:
 * Gemini (including spare keys) -> Groq -> OpenRouter -> Ollama -> OpenAI -> Claude.
 * An Ollama primary run NEVER falls back to the cloud.
 * Never logs API keys.
 */
object LlmClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    suspend fun generateText(
        settings: AppSettings,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.3
    ): Result<LlmResponse> = withContext(Dispatchers.IO) {
        val targets = buildFallbackTargets(settings)
        if (targets.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No AI provider key configured. Add an API key in Settings first.")
            )
        }

        var lastError = "All AI providers failed."
        for ((provider, apiKey) in targets) {
            val model = settings.modelFor(provider)
            val result = callSingleProvider(
                provider = provider,
                apiKey = apiKey,
                model = model,
                ollamaUrl = settings.ollamaBaseUrl,
                systemPrompt = systemPrompt,
                userPrompt = userPrompt,
                temperature = temperature
            )
            if (result.isSuccess) {
                return@withContext Result.success(
                    LlmResponse(result.getOrThrow(), provider, model)
                )
            } else {
                lastError = "${provider.displayName}: ${result.exceptionOrNull()?.message}"
            }
        }
        Result.failure(IllegalStateException(lastError))
    }

    private fun buildFallbackTargets(settings: AppSettings): List<Pair<AiProvider, String>> {
        // An Ollama primary run NEVER falls back to the cloud
        if (settings.primaryProvider == AiProvider.OLLAMA) {
            return listOf(AiProvider.OLLAMA to "")
        }
        val order = listOf(
            settings.primaryProvider,
            AiProvider.GEMINI,
            AiProvider.GROQ,
            AiProvider.OPENROUTER,
            AiProvider.OLLAMA,
            AiProvider.OPENAI,
            AiProvider.ANTHROPIC
        ).distinct()

        val targets = mutableListOf<Pair<AiProvider, String>>()
        for (provider in order) {
            when (provider) {
                AiProvider.GEMINI -> {
                    settings.allGeminiKeys().forEach { key -> targets.add(provider to key) }
                }
                AiProvider.GROQ -> {
                    settings.allGroqKeys().forEach { key -> targets.add(provider to key) }
                }
                AiProvider.OLLAMA -> {
                    if (settings.ollamaBaseUrl.isNotBlank() && settings.primaryProvider == AiProvider.OLLAMA) {
                        targets.add(provider to "")
                    }
                }
                else -> {
                    val key = settings.apiKeys[provider].orEmpty().trim()
                    if (key.isNotEmpty()) targets.add(provider to key)
                }
            }
        }
        return targets
    }

    private fun callSingleProvider(
        provider: AiProvider,
        apiKey: String,
        model: String,
        ollamaUrl: String,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double
    ): Result<String> = try {
        val cleanKey = apiKey.replace(Regex("[\\r\\n\\s]+"), "")
        val cleanModel = model.replace(Regex("[\\r\\n\\s]+"), "")
        val request = when (provider) {
            AiProvider.GEMINI -> {
                val payload = JSONObject()
                    .put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                    )
                    .put(
                        "contents",
                        JSONArray().put(
                            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", userPrompt)))
                        )
                    )
                    .put("generationConfig", JSONObject().put("temperature", temperature))
                Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent?key=$cleanKey")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
            }
            AiProvider.ANTHROPIC -> {
                val payload = JSONObject()
                    .put("model", model)
                    .put("max_tokens", 4096)
                    .put("system", systemPrompt)
                    .put("temperature", temperature)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", userPrompt)))
                Request.Builder()
                    .url("https://api.anthropic.com/v1/messages")
                    .header("x-api-key", cleanKey)
                    .header("anthropic-version", "2023-06-01")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
            }
            AiProvider.OLLAMA -> {
                val clean = ollamaUrl.trim().trimEnd('/')
                val payload = JSONObject()
                    .put("model", cleanModel)
                    .put("stream", false)
                    .put("system", systemPrompt)
                    .put("prompt", userPrompt)
                Request.Builder()
                    .url("$clean/api/generate")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
            }
            else -> {
                // OpenAI-compatible (Groq, OpenRouter, OpenAI)
                val endpoint = when (provider) {
                    AiProvider.GROQ -> "https://api.groq.com/openai/v1/chat/completions"
                    AiProvider.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
                    else -> "https://api.openai.com/v1/chat/completions"
                }
                val messages = JSONArray()
                    .put(JSONObject().put("role", "system").put("content", systemPrompt))
                    .put(JSONObject().put("role", "user").put("content", userPrompt))
                val payload = JSONObject()
                    .put("model", cleanModel)
                    .put("temperature", temperature)
                    .put("messages", messages)
                Request.Builder()
                    .url(endpoint)
                    .header("Authorization", "Bearer $cleanKey")
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
            }
        }

        client.newCall(request).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return Result.failure(IllegalStateException("HTTP ${resp.code}"))
            }
            val text = when (provider) {
                AiProvider.GEMINI -> JSONObject(raw)
                    .optJSONArray("candidates")?.optJSONObject(0)
                    ?.optJSONObject("content")?.optJSONArray("parts")
                    ?.optJSONObject(0)?.optString("text").orEmpty()
                AiProvider.ANTHROPIC -> JSONObject(raw)
                    .optJSONArray("content")?.optJSONObject(0)
                    ?.optString("text").orEmpty()
                AiProvider.OLLAMA -> JSONObject(raw).optString("response").orEmpty()
                else -> JSONObject(raw)
                    .optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            }
            if (text.isBlank()) Result.failure(IllegalStateException("Empty model response"))
            else Result.success(text)
        }
    } catch (ce: kotlinx.coroutines.CancellationException) {
        throw ce
    } catch (t: Throwable) {
        Result.failure(IllegalStateException(t.message ?: t.javaClass.simpleName))
    }
}
