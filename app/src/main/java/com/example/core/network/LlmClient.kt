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
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class LlmResponse(
    val text: String,
    val providerUsed: AiProvider,
    val modelUsed: String
)

/**
 * Resilient multi-provider LLM client with:
 * - Automatic model fallback + live model discovery (GET /models) when models return 400/404/503
 * - Smart key rotation with in-memory cooldowns (respecting Retry-After) & instant reset on Settings save
 * - Strict ASCII key/model sanitization (removes invisible WhatsApp/Notes unicode chars & `models/` prefix)
 * - Gemini `role: "user"`, `x-goog-api-key` header (with single `?key=` fallback), thinking-part filtering,
 *   and systemInstruction / generationConfig fallback on HTTP 400
 * - Groq temperature clamping (0.01..1.5), unsupported-param retry, and prompt trimming on HTTP 400/413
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
    // Keyed by "provider:keyHash" -> discovered live models + timestamp
    private val liveModelCache = ConcurrentHashMap<String, Pair<Long, List<String>>>()

    private val GEMINI_FALLBACK_MODELS = listOf(
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.0-flash",
        "gemini-flash-latest"
    )

    private val GROQ_FALLBACK_MODELS = listOf(
        "llama-3.3-70b-versatile",
        "llama-3.1-8b-instant",
        "openai/gpt-oss-120b",
        "openai/gpt-oss-20b"
    )

    private val EXCLUDED_GEMINI_MODEL_TOKENS = listOf(
        "embedding", "imagen", "tts", "native-audio", "live", "aqa", "veo",
        "image-generation", "robotics", "computer-use", "learnlm", "bisheng"
    )

    private val EXCLUDED_GROQ_MODEL_TOKENS = listOf(
        "whisper", "guard", "tts", "playai", "orpheus", "safeguard"
    )

    fun resetCaches() {
        cooldownUntil.clear()
        badKeysUntil.clear()
        liveModelCache.clear()
    }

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
        val overloadedModels = mutableSetOf<String>()
        val discoveredForProvider = mutableSetOf<AiProvider>()

        data class Attempt(val provider: AiProvider, val apiKey: String, val keyIdx: Int, val model: String)

        val groupedByProvider = providerKeys.groupBy { it.first }
        val queue = ArrayDeque<Attempt>()
        val queuedKeys = mutableSetOf<String>()

        fun enqueue(provider: AiProvider, models: List<String>, pairs: List<Pair<AiProvider, String>>) {
            for (model in models) {
                pairs.forEachIndexed { idx, (_, key) ->
                    val attKey = "${provider.id}:${key.hashCode()}:$model"
                    if (queuedKeys.add(attKey)) {
                        queue.addLast(Attempt(provider, key, idx + 1, model))
                    }
                }
            }
        }

        for ((provider, pairs) in groupedByProvider) {
            enqueue(provider, candidateModels(provider, settings.modelFor(provider)), pairs)
        }

        var attemptCount = 0
        var waitedForCooldown = false

        while (queue.isNotEmpty() && attemptCount < 18) {
            val att = queue.removeFirst()
            val keyTag = keySlotId(att.provider, att.apiKey)
            val coolKey = "$keyTag:${att.model}"
            val modelTag = "${att.provider.id}:${att.model}"
            val ts = System.currentTimeMillis()

            if (modelTag in overloadedModels) continue
            if (ts < (badKeysUntil[keyTag] ?: 0L)) continue
            if (ts < (cooldownUntil[coolKey] ?: 0L)) {
                // If nothing else is left, wait briefly once and try it
                if (queue.isEmpty() && !waitedForCooldown) {
                    val waitMs = ((cooldownUntil[coolKey] ?: ts) - ts).coerceIn(0L, 4_000L)
                    if (waitMs > 300L) {
                        waitedForCooldown = true
                        onStatus?.invoke("Waiting ${(waitMs / 1000.0).toInt().coerceAtLeast(1)}s for rate-limit cooldown...")
                        delay(waitMs)
                    }
                } else {
                    continue
                }
            }

            if (attemptCount > 0) {
                onStatus?.invoke("Trying ${att.provider.displayName} (${att.model}, key #${att.keyIdx})...")
            }
            attemptCount++

            var effectiveUserPrompt = userPrompt
            var mergeSystemIntoUser = false
            var omitGenConfig = false
            var useQueryKeyAuth = false
            var maxLocalRetries = 1
            var localAttempt = 0

            while (localAttempt <= maxLocalRetries && maxLocalRetries <= 4) {
                localAttempt++
                val outcome = callSingleProvider(
                    provider = att.provider,
                    apiKey = att.apiKey,
                    model = att.model,
                    ollamaUrl = settings.ollamaBaseUrl,
                    systemPrompt = systemPrompt,
                    userPrompt = effectiveUserPrompt,
                    temperature = temperature,
                    mergeSystemIntoUser = mergeSystemIntoUser,
                    omitGenConfig = omitGenConfig,
                    useQueryKeyAuth = useQueryKeyAuth
                )

                val text = outcome.first
                if (text != null) {
                    cooldownUntil.remove(coolKey)
                    badKeysUntil.remove(keyTag)
                    return@withContext Result.success(LlmResponse(text, att.provider, att.model))
                }

                val err = outcome.second!!
                val lower = err.message.lowercase()
                val compactMsg = "${att.provider.displayName} (${att.model}): HTTP ${err.code}" +
                    if (err.message.isNotBlank()) " - ${err.message}" else ""
                if (errorSummaries.size < 4) errorSummaries.add(compactMsg)

                // Invalid API key -> stop retrying this key immediately
                if (err.isInvalidKey || err.code == 401 || err.code == 403) {
                    // One-time fallback to `?key=` query param only if header seemed dropped/rejected on 400
                    if (att.provider == AiProvider.GEMINI && err.code == 400 && !useQueryKeyAuth &&
                        (lower.contains("missing") || lower.contains("unregistered"))
                    ) {
                        useQueryKeyAuth = true
                        maxLocalRetries++
                        continue
                    }
                    badKeysUntil[keyTag] = System.currentTimeMillis() + 3 * 60_000L
                    break
                }

                // HTTP 400 handling: progressively simplify request payload once
                if (err.code == 400) {
                    if (!mergeSystemIntoUser && (lower.contains("system") || lower.contains("instruction") || lower.contains("role"))) {
                        mergeSystemIntoUser = true
                        maxLocalRetries++
                        continue
                    }
                    if (!omitGenConfig && (lower.contains("temperature") || lower.contains("generation") || lower.contains("unsupported") || lower.contains("invalid argument") || lower.contains("invalid_argument"))) {
                        omitGenConfig = true
                        mergeSystemIntoUser = true
                        maxLocalRetries++
                        continue
                    }
                    if (err.isTooLarge && effectiveUserPrompt.length > 6_000) {
                        effectiveUserPrompt = effectiveUserPrompt.take(6_000) + "\n[truncated to fit model limit]"
                        maxLocalRetries++
                        continue
                    }
                    // Otherwise mark model bad for this session & discover live models once
                    cooldownUntil[coolKey] = System.currentTimeMillis() + 5 * 60_000L
                    if (att.provider in listOf(AiProvider.GEMINI, AiProvider.GROQ) && discoveredForProvider.add(att.provider)) {
                        val live = discoverLiveModels(att.provider, att.apiKey)
                        val pairs = groupedByProvider[att.provider].orEmpty()
                        if (live.isNotEmpty() && pairs.isNotEmpty()) {
                            onStatus?.invoke("Found ${live.size} active ${att.provider.displayName} model(s) — retrying...")
                            enqueue(att.provider, live.take(4), pairs)
                        }
                    }
                    break
                }

                // Prompt / token length too large (413)
                if (err.isTooLarge && effectiveUserPrompt.length > 6_000) {
                    effectiveUserPrompt = effectiveUserPrompt.take(6_000) + "\n[truncated to fit model limit]"
                    maxLocalRetries++
                    continue
                }

                // Transient 503/5xx overload -> cool down and jump straight to next fallback model
                if (err.isRetryableOverload) {
                    cooldownUntil[coolKey] = System.currentTimeMillis() + 25_000L
                    overloadedModels.add(modelTag)
                    if (localAttempt == 1 && queue.isEmpty()) {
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
                    if (localAttempt == 1 && queue.isEmpty() && (err.retryAfterSec ?: 0L) <= 6L) {
                        delay(((err.retryAfterSec ?: 3L).coerceIn(1L, 6L)) * 1_000L)
                        continue
                    }
                    break
                }

                // Model deprecated / not found (404) -> discover live models once & continue
                if (err.isModelUnavailable || err.code == 404) {
                    cooldownUntil[coolKey] = System.currentTimeMillis() + 10 * 60_000L
                    if (att.provider in listOf(AiProvider.GEMINI, AiProvider.GROQ) && discoveredForProvider.add(att.provider)) {
                        val live = discoverLiveModels(att.provider, att.apiKey)
                        val pairs = groupedByProvider[att.provider].orEmpty()
                        if (live.isNotEmpty() && pairs.isNotEmpty()) {
                            onStatus?.invoke("Model not found — trying live ${att.provider.displayName} model ${live.first()}...")
                            enqueue(att.provider, live.take(4), pairs)
                        }
                    }
                    break
                }

                break
            }
        }

        val hint = buildString {
            append(errorSummaries.joinToString(" | ").ifBlank { "All AI providers failed." })
            val joined = errorSummaries.joinToString(" ")
            when {
                joined.contains("400") -> append(" — Check API key validity & Model ID in Settings (tap 'Test key' to pick an active model).")
                joined.contains("503") -> append(" — Server temporarily overloaded; try again in a minute or add a Groq key.")
                joined.contains("429") -> append(" — Rate limit/quota hit; wait ~1 min or add a spare key.")
            }
        }
        Result.failure(IllegalStateException(hint))
    }

    fun candidateModels(provider: AiProvider, preferredModel: String): List<String> {
        val clean = sanitizeModelId(preferredModel).ifBlank { provider.defaultModel }
        return when (provider) {
            AiProvider.GEMINI -> {
                val safePreferred = if (isGeminiTextModel(clean)) listOf(clean) else emptyList()
                (safePreferred + GEMINI_FALLBACK_MODELS).distinct()
            }
            AiProvider.GROQ -> {
                val safePreferred = if (isGroqChatModel(clean)) listOf(clean) else emptyList()
                (safePreferred + GROQ_FALLBACK_MODELS).distinct()
            }
            else -> listOf(clean)
        }
    }

    fun isGeminiTextModel(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return lower.contains("gemini") && EXCLUDED_GEMINI_MODEL_TOKENS.none { lower.contains(it) }
    }

    fun isGroqChatModel(modelId: String): Boolean {
        val lower = modelId.lowercase()
        return lower.isNotBlank() && EXCLUDED_GROQ_MODEL_TOKENS.none { lower.contains(it) }
    }

    fun discoverLiveModels(provider: AiProvider, apiKey: String): List<String> {
        val cleanKey = sanitizeToken(apiKey)
        if (cleanKey.isEmpty()) return emptyList()
        val cacheKey = "${provider.id}:${cleanKey.hashCode()}"
        val now = System.currentTimeMillis()
        liveModelCache[cacheKey]?.let { (savedAt, models) ->
            if (now - savedAt < 30 * 60_000L && models.isNotEmpty()) return models
        }
        return try {
            val req = when (provider) {
                AiProvider.GEMINI -> Request.Builder()
                    .url("https://generativelanguage.googleapis.com/v1beta/models")
                    .header("x-goog-api-key", cleanKey)
                    .get()
                    .build()
                AiProvider.GROQ -> Request.Builder()
                    .url("https://api.groq.com/openai/v1/models")
                    .header("Authorization", "Bearer $cleanKey")
                    .get()
                    .build()
                else -> return emptyList()
            }
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string().orEmpty()
                val root = JSONObject(body)
                val found = when (provider) {
                    AiProvider.GEMINI -> {
                        val arr = root.optJSONArray("models") ?: return emptyList()
                        buildList {
                            for (i in 0 until arr.length()) {
                                val obj = arr.optJSONObject(i) ?: continue
                                val name = obj.optString("name", "").removePrefix("models/")
                                if (!isGeminiTextModel(name)) continue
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
                        )
                    }
                    AiProvider.GROQ -> {
                        val arr = root.optJSONArray("data") ?: return emptyList()
                        buildList {
                            for (i in 0 until arr.length()) {
                                val id = arr.optJSONObject(i)?.optString("id").orEmpty()
                                if (isGroqChatModel(id)) add(id)
                            }
                        }.sortedWith(
                            compareByDescending<String> { it.contains("llama-3.3") || it.contains("gpt-oss") }
                                .thenByDescending { it.contains("llama-3.1") || it.contains("qwen") }
                                .thenBy { it }
                        )
                    }
                    else -> emptyList()
                }
                if (found.isNotEmpty()) {
                    liveModelCache[cacheKey] = now to found
                }
                found
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    /** Strips whitespace, quotes, and any invisible non-ASCII characters (e.g. from WhatsApp/Notes). */
    fun sanitizeToken(raw: String): String =
        raw.trim().trim('"', '\'').replace(Regex("[^\\x21-\\x7E]"), "")

    fun sanitizeModelId(raw: String): String =
        sanitizeToken(raw).removePrefix("models/").trim('/')

    fun extractApiErrorMessage(rawBody: String, secretKeyToMask: String = ""): String {
        if (rawBody.isBlank()) return ""
        val extracted = try {
            val trimmed = rawBody.trim()
            val obj = if (trimmed.startsWith("[")) {
                JSONArray(trimmed).optJSONObject(0) ?: JSONObject()
            } else {
                JSONObject(trimmed)
            }
            val errObj = obj.optJSONObject("error")
            val status = errObj?.optString("status").orEmpty().ifBlank { errObj?.optString("code").orEmpty() }
            val msg = errObj?.optString("message").orEmpty()
                .ifBlank { obj.optString("message", "") }
                .ifBlank { trimmed.take(140) }
            if (status.isNotBlank() && !msg.contains(status, ignoreCase = true) && status.any { it.isLetter() }) {
                "$status: $msg"
            } else {
                msg
            }
        } catch (_: Throwable) {
            rawBody.take(120)
        }
        var cleaned = extracted.replace(Regex("\\s+"), " ").trim()
        if (secretKeyToMask.length >= 8) {
            cleaned = cleaned.replace(secretKeyToMask, "***")
        }
        return cleaned.take(160)
    }

    fun extractGeminiText(rawBody: String): String {
        return try {
            val root = JSONObject(rawBody)
            val parts = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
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
        mergeSystemIntoUser: Boolean,
        omitGenConfig: Boolean,
        useQueryKeyAuth: Boolean
    ): Pair<String?, CallError?> = try {
        val cleanKey = sanitizeToken(apiKey)
        val cleanModel = sanitizeModelId(model)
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
                        JSONObject()
                            .put("role", "user")
                            .put("parts", JSONArray().put(JSONObject().put("text", contentText)))
                    )
                )
                if (!omitGenConfig) {
                    payload.put(
                        "generationConfig",
                        JSONObject().put("temperature", temperature.coerceIn(0.0, 2.0))
                    )
                }
                val baseUrl = "https://generativelanguage.googleapis.com/v1beta/models/$cleanModel:generateContent"
                val builder = Request.Builder()
                if (useQueryKeyAuth) {
                    val encoded = URLEncoder.encode(cleanKey, "UTF-8")
                    builder.url("$baseUrl?key=$encoded")
                } else {
                    builder.url(baseUrl).header("x-goog-api-key", cleanKey)
                }
                builder.post(payload.toString().toRequestBody(jsonMedia)).build()
            }
            AiProvider.ANTHROPIC -> {
                val payload = JSONObject()
                    .put("model", cleanModel)
                    .put("max_tokens", 4096)
                    .put("system", systemPrompt)
                    .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", userPrompt)))
                if (!omitGenConfig) {
                    payload.put("temperature", temperature.coerceIn(0.0, 1.0))
                }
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
                val endpoint = when (provider) {
                    AiProvider.GROQ -> "https://api.groq.com/openai/v1/chat/completions"
                    AiProvider.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
                    else -> "https://api.openai.com/v1/chat/completions"
                }
                val messages = JSONArray()
                if (mergeSystemIntoUser) {
                    val combined = if (systemPrompt.isNotBlank()) "$systemPrompt\n\n$userPrompt" else userPrompt
                    messages.put(JSONObject().put("role", "user").put("content", combined))
                } else {
                    if (systemPrompt.isNotBlank()) {
                        messages.put(JSONObject().put("role", "system").put("content", systemPrompt))
                    }
                    messages.put(JSONObject().put("role", "user").put("content", userPrompt))
                }
                val payload = JSONObject()
                    .put("model", cleanModel)
                    .put("messages", messages)
                if (!omitGenConfig) {
                    payload.put("temperature", temperature.coerceIn(0.01, 1.5))
                }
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
                val detail = extractApiErrorMessage(raw, cleanKey)
                val lower = detail.lowercase()
                val retryAfter = resp.header("Retry-After")?.toLongOrNull()
                val isInvalidKey = resp.code in listOf(401, 403) ||
                    lower.contains("api key not valid") ||
                    lower.contains("api_key_invalid") ||
                    lower.contains("invalid api key") ||
                    lower.contains("api key expired") ||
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
