package com.example.core.network

import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class LlmResponse(
    val text: String,
    val providerUsed: AiProvider,
    val modelUsed: String
)

/**
 * Resilient multi-provider LLM client with:
 * - Automatic model fallback per provider (fixes 503 overload, 429 quota, and 400/404 model issues)
 * - Smart key rotation with in-memory cooldowns (respecting Retry-After)
 * - Gemini `x-goog-api-key` header + thinking-part filtering + systemInstruction fallback
 * - Real API error message extraction (never hides why HTTP 400/429/503 happened)
 * - Automatic prompt trimming if Groq/OpenAI reports context/token size HTTP 400/413
 * Never logs or exposes API keys.
 */
object LlmClient {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    // Keyed by "provider:keyHash:model" -> epoch millis when cooldown expires
    private val cooldownUntil = ConcurrentHashMap<String, Long>()
    // Keyed by "provider:keyHash" -> epoch millis for invalid/rejected keys
    private val badKeysUntil = ConcurrentHashMap<String, Long>()

    private val GEMINI_FALLBACK_MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-flash-latest",
        "gemini-3.5-flash"
    )

    private val GROQ_FALLBACK_MODELS = listOf(
        "llama-3.3-70b-versatile",
        "llama-3.1-8b-instant",
        "openai/gpt-oss-120b",
        "openai/gpt-oss-20b"
    )

    private data class CallError(
        val code: Int,
        val message: String,
        val retryAfterSec: Long? = null,
        val isInvalidKey: Boolean = false,
        val isModelUnavailable: Boolean = false,
        val isTooLarge: Boolean = false
    ) {
        val isRetryableOverload: Boolean get() = code == 500 || code == 502 || code == 503 || code == 504
        val isRateLimited: Boolean get() = code == 429
    }

    suspend fun generateText(
        settings: AppSettings,
        systemPrompt: String,
        userPrompt: String,
        temperature: Double = 0.3,
        onStatus: ((String) -> Unit)? = null
    ): Result<LlmResponse> = withContext(Dispatchers.IO) {
        val providerKeys = buildFallbackTargets(settings)
        if (providerKeys.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException("No valid AI API key configured. Check your keys in Settings (make sure Gemini keys aren't in the Groq box or vice versa).")
            )
        }

        val now = System.currentTimeMillis()
        val errorSummaries = linkedSetOf<String>()

        // Build full attempt list ordered by: provider priority -> model priority -> key rotation
        // Rotating models after exhausting keys per model maximizes free-tier quota & bypasses 503 overloaded models.
        data class Attempt(val provider: AiProvider, val apiKey: String, val keyIdx: Int, val model: String)

        val attempts = mutableListOf<Attempt>()
        val groupedByProvider = providerKeys.groupBy { it.first }
        for ((provider, pairs) in groupedByProvider) {
            val models = candidateModels(provider, settings.modelFor(provider))
            for (model in models) {
                pairs.forEachIndexed { idx, (_, key) ->
                    attempts.add(Attempt(provider, key, idx + 1, model))
                }
            }
        }

        // First pass skips cooled-down or known-bad targets; if all were cooling down, wait briefly and try soonest
        val activeAttempts = attempts.filter { att ->
            val keyTag = keySlotId(att.provider, att.apiKey)
            val badExp = badKeysUntil[keyTag] ?: 0L
            val coolExp = cooldownUntil["$keyTag:${att.model}"] ?: 0L
            now >= badExp && now >= coolExp
        }
        val orderedAttempts = if (activeAttempts.isNotEmpty()) {
            activeAttempts
        } else {
            val validOnes = attempts.filter { now >= (badKeysUntil[keySlotId(it.provider, it.apiKey)] ?: 0L) }
            val fallbackPool = if (validOnes.isNotEmpty()) validOnes else attempts
            val soonest = fallbackPool.minOfOrNull {
                cooldownUntil["${keySlotId(it.provider, it.apiKey)}:${it.model}"] ?: 0L
            } ?: 0L
            val waitMs = (soonest - now).coerceIn(0L, 4_000L)
            if (waitMs > 300L) {
                onStatus?.invoke("Waiting ${(waitMs / 1000.0).toInt().coerceAtLeast(1)}s for rate-limit cooldown...")
                delay(waitMs)
            }
            fallbackPool.take(6)
        }

        val overloadedModels = mutableSetOf<String>()

        for ((attemptIdx, att) in orderedAttempts.withIndex()) {
            val keyTag = keySlotId(att.provider, att.apiKey)
            val coolKey = "$keyTag:${att.model}"
            val modelTag = "${att.provider.id}:${att.model}"

            // If this model just returned 503 (overloaded), don't hammer it with every spare key
            if (modelTag in overloadedModels) continue
            // If this key was just rejected (401/403/invalid), skip remaining models for this key
            if (System.currentTimeMillis() < (badKeysUntil[keyTag] ?: 0L)) continue

            if (attemptIdx > 0) {
                onStatus?.invoke("Trying ${att.provider.displayName} (${att.model}, key #${att.keyIdx})...")
            }

            var effectiveUserPrompt = userPrompt
            var mergeSystemIntoUser = false
            var maxLocalRetries = 1
            var localAttempt = 0

            while (localAttempt <= maxLocalRetries) {
                localAttempt++
                val outcome = callSingleProvider(
                    provider = att.provider,
                    apiKey = att.apiKey,
                    model = att.model,
                    ollamaUrl = settings.ollamaBaseUrl,
                    systemPrompt = systemPrompt,
                    userPrompt = effectiveUserPrompt,
                    temperature = temperature,
                    mergeSystemIntoUser = mergeSystemIntoUser
                )

                val text = outcome.first
                if (text != null) {
                    cooldownUntil.remove(coolKey)
                    badKeysUntil.remove(keyTag)
                    return@withContext Result.success(LlmResponse(text, att.provider, att.model))
                }

                val err = outcome.second!!
                val compactMsg = "${att.provider.displayName} (${att.model}): HTTP ${err.code}" +
                    if (err.message.isNotBlank()) " - ${err.message}" else ""
                if (errorSummaries.size < 4) errorSummaries.add(compactMsg)

                // Handle invalid API key -> stop retrying this key immediately
                if (err.isInvalidKey || err.code == 401 || err.code == 403) {
                    badKeysUntil[keyTag] = System.currentTimeMillis() + 5 * 60_000L
                    break
                }

                // Gemini 400 rejecting systemInstruction -> retry once with merged prompt
                if (att.provider == AiProvider.GEMINI && err.code == 400 && !mergeSystemIntoUser &&
                    err.message.contains("system", ignoreCase = true)
                ) {
                    mergeSystemIntoUser = true
                    maxLocalRetries++
                    continue
                }

                // Prompt / token length too large (common on Groq free tier) -> trim and retry once
                if (err.isTooLarge && effectiveUserPrompt.length > 7_000) {
                    effectiveUserPrompt = effectiveUserPrompt.take(7_000) + "\n[truncated to fit model limit]"
                    maxLocalRetries++
                    continue
                }

                // Transient 503/5xx overload -> cool down and jump straight to next fallback model
                if (err.isRetryableOverload) {
                    val coolMs = 25_000L
                    cooldownUntil[coolKey] = System.currentTimeMillis() + coolMs
                    overloadedModels.add(modelTag)
                    if (localAttempt == 1 && orderedAttempts.size <= 3) {
                        onStatus?.invoke("${att.model} overloaded (503) — retrying shortly...")
                        delay(1_800L)
                        continue
                    }
                    break
                }

                // Rate limit 429 -> put this key+model on cooldown and rotate immediately
                if (err.isRateLimited) {
                    val waitSec = (err.retryAfterSec ?: 35L).coerceIn(10L, 90L)
                    cooldownUntil[coolKey] = System.currentTimeMillis() + waitSec * 1_000L
                    if (localAttempt == 1 && orderedAttempts.size == 1 && (err.retryAfterSec ?: 0L) <= 6L) {
                        delay(((err.retryAfterSec ?: 3L).coerceIn(1L, 6L)) * 1_000L)
                        continue
                    }
                    break
                }

                // Model deprecated/not found or bad model param -> skip to next model
                if (err.isModelUnavailable || err.code == 404) {
                    cooldownUntil[coolKey] = System.currentTimeMillis() + 10 * 60_000L
                    break
                }

                // Any other 400 error -> move on to next model/provider
                break
            }
        }

        val hint = buildString {
            append(errorSummaries.joinToString(" | ").ifBlank { "All AI providers failed." })
            val joined = errorSummaries.joinToString(" ")
            when {
                joined.contains("503") -> append(" — Server temporarily overloaded; try again in a minute or add a Groq key.")
                joined.contains("429") -> append(" — Rate limit/quota hit; wait ~1 min or add a spare key.")
                joined.contains("400") -> append(" — Check your Model ID and API key in Settings.")
            }
        }
        Result.failure(IllegalStateException(hint))
    }

    fun candidateModels(provider: AiProvider, preferredModel: String): List<String> {
        val clean = sanitizeToken(preferredModel).ifBlank { provider.defaultModel }
        return when (provider) {
            AiProvider.GEMINI -> (listOf(clean) + GEMINI_FALLBACK_MODELS).distinct()
            AiProvider.GROQ -> (listOf(clean) + GROQ_FALLBACK_MODELS).distinct()
            else -> listOf(clean)
        }
    }

    fun sanitizeToken(raw: String): String =
        raw.trim().trim('"', '\'').replace(Regex("[\\r\\n\\s]+"), "")

    fun extractApiErrorMessage(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return try {
            val root = JSONObject(rawBody)
            val errObj = root.optJSONObject("error")
            val msg = errObj?.optString("message").orEmpty()
                .ifBlank { root.optString("message", "") }
                .ifBlank { rawBody.take(140) }
            msg.replace(Regex("\\s+"), " ").trim().take(120)
        } catch (_: Throwable) {
            rawBody.replace(Regex("\\s+"), " ").trim().take(100)
        }
    }

    fun extractGeminiText(rawBody: String): String {
        return try {
            val root = JSONObject(rawBody)
            val parts = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
            // Skip internal reasoning/thought parts emitted by Gemini 2.5/3.x thinking models
            val nonThoughtTexts = buildList {
                for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.optBoolean("thought", false)) continue
                    val t = p.optString("text", "")
                    if (t.isNotBlank()) add(t)
                }
            }
            if (nonThoughtTexts.isNotEmpty()) {
                nonThoughtTexts.joinToString("\n").trim()
            } else {
                parts.optJSONObject(0)?.optString("text").orEmpty().trim()
            }
        } catch (_: Throwable) {
            ""
        }
    }

    private fun keySlotId(provider: AiProvider, key: String): String =
        "${provider.id}:${key.hashCode()}"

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
                    val key = sanitizeToken(settings.apiKeys[provider].orEmpty())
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
        temperature: Double,
        mergeSystemIntoUser: Boolean
    ): Pair<String?, CallError?> = try {
        val cleanKey = sanitizeToken(apiKey)
        val cleanModel = sanitizeToken(model)
        val request = when (provider) {
            AiProvider.GEMINI -> {
                val payload = JSONObject()
                if (!mergeSystemIntoUser && systemPrompt.isNotBlank()) {
                    payload.put(
                        "systemInstruction",
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                    )
                }
                val contentText = if (mergeSystemIntoUser && systemPrompt.isNotBlank()) {
                    "$systemPrompt\n\n$userPrompt"
                } else {
                    userPrompt
                }
                payload.put(
                    "contents",
                    JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", contentText)))
                    )
                )
                payload.put("generationConfig", JSONObject().put("temperature", temperature))
                Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent")
                    .header("x-goog-api-key", cleanKey)
                    .post(payload.toString().toRequestBody(jsonMedia))
                    .build()
            }
            AiProvider.ANTHROPIC -> {
                val payload = JSONObject()
                    .put("model", cleanModel)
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
                val detail = extractApiErrorMessage(raw)
                val lower = detail.lowercase()
                val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                val isInvalidKey = resp.code in listOf(401, 403) ||
                    lower.contains("api key not valid") ||
                    lower.contains("api_key_invalid") ||
                    lower.contains("invalid api key") ||
                    lower.contains("permission denied")
                val isModelMissing = resp.code == 404 ||
                    lower.contains("model not found") ||
                    lower.contains("not supported for generatecontent") ||
                    lower.contains("decommissioned") ||
                    lower.contains("does not exist")
                val isTooLarge = resp.code == 413 ||
                    lower.contains("context length") ||
                    lower.contains("request too large") ||
                    lower.contains("maximum context") ||
                    lower.contains("tokens per minute") ||
                    (resp.code == 400 && lower.contains("token"))
                return null to CallError(
                    code = resp.code,
                    message = detail,
                    retryAfterSec = retryAfter,
                    isInvalidKey = isInvalidKey,
                    isModelUnavailable = isModelMissing,
                    isTooLarge = isTooLarge
                )
            }
            val text = when (provider) {
                AiProvider.GEMINI -> extractGeminiText(raw)
                AiProvider.ANTHROPIC -> JSONObject(raw)
                    .optJSONArray("content")?.optJSONObject(0)
                    ?.optString("text").orEmpty()
                AiProvider.OLLAMA -> JSONObject(raw).optString("response").orEmpty()
                else -> JSONObject(raw)
                    .optJSONArray("choices")?.optJSONObject(0)
                    ?.optJSONObject("message")?.optString("content").orEmpty()
            }
            if (text.isBlank()) {
                null to CallError(code = 200, message = "Empty model response")
            } else {
                text to null
            }
        }
    } catch (ce: kotlinx.coroutines.CancellationException) {
        throw ce
    } catch (t: Throwable) {
        null to CallError(code = 0, message = t.message?.take(120) ?: t.javaClass.simpleName)
    }
}
