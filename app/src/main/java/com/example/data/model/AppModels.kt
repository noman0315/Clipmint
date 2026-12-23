package com.example.data.model

enum class AiProvider(
    val id: String,
    val displayName: String,
    val tierLabel: String,
    val defaultModel: String,
    val keyUrl: String,
    val requiresKey: Boolean
) {
    GEMINI(
        id = "gemini",
        displayName = "Google Gemini",
        tierLabel = "Free tier",
        defaultModel = "gemini-2.5-flash",
        keyUrl = "https://aistudio.google.com/app/apikey",
        requiresKey = true
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        tierLabel = "Free tier",
        defaultModel = "llama-3.3-70b-versatile",
        keyUrl = "https://console.groq.com/keys",
        requiresKey = true
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        tierLabel = "Free models",
        defaultModel = "openrouter/free",
        keyUrl = "https://openrouter.ai/keys",
        requiresKey = true
    ),
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        tierLabel = "Paid",
        defaultModel = "gpt-4o-mini",
        keyUrl = "https://platform.openai.com/api-keys",
        requiresKey = true
    ),
    ANTHROPIC(
        id = "anthropic",
        displayName = "Anthropic Claude",
        tierLabel = "Paid",
        defaultModel = "claude-opus-5-5",
        keyUrl = "https://console.anthropic.com/settings/keys",
        requiresKey = true
    ),
    OLLAMA(
        id = "ollama",
        displayName = "Ollama (Local Wi-Fi)",
        tierLabel = "Free local",
        defaultModel = "llama3.2",
        keyUrl = "https://ollama.com/download",
        requiresKey = false
    );

    companion object {
        fun fromId(id: String?): AiProvider =
            entries.firstOrNull { it.id == id } ?: GEMINI

        fun detectFromKeyPrefix(rawKey: String): AiProvider? {
            val trimmed = rawKey.trim()
            return when {
                trimmed.startsWith("sk-or-") -> OPENROUTER
                trimmed.startsWith("sk-ant-") -> ANTHROPIC
                trimmed.startsWith("gsk_") -> GROQ
                trimmed.startsWith("AIza") || trimmed.startsWith("AQ.") -> GEMINI
                trimmed.startsWith("sk-") -> OPENAI
                else -> null
            }
        }
    }
}

enum class ThemeMode(val id: String, val label: String) {
    SYSTEM("system", "System"),
    DARK("dark", "Dark"),
    LIGHT("light", "Light");

    companion object {
        fun fromId(id: String?): ThemeMode =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

enum class VideoEncoderMode(val id: String, val label: String) {
    AUTO("auto", "Auto"),
    HARDWARE("hardware", "Hardware (MediaCodec)"),
    SOFTWARE("software", "Software (libx264)");

    companion object {
        fun fromId(id: String?): VideoEncoderMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class TranscriptionEngine(val id: String, val label: String, val note: String) {
    GROQ_WHISPER(
        "groq_whisper",
        "Groq Whisper (Recommended)",
        "Uploads audio chunks to Groq for word-level timestamps."
    ),
    GEMINI_AUDIO(
        "gemini_audio",
        "Gemini Audio",
        "Uploads audio to Gemini. Word timing is less accurate."
    );

    companion object {
        fun fromId(id: String?): TranscriptionEngine =
            entries.firstOrNull { it.id == id } ?: GROQ_WHISPER
    }
}

enum class AppLanguage(val tag: String, val displayName: String) {
    ENGLISH("en", "English"),
    HINDI("hi", "हिन्दी (Hindi)"),
    SPANISH("es", "Español"),
    PORTUGUESE("pt", "Português"),
    FRENCH("fr", "Français"),
    GERMAN("de", "Deutsch"),
    JAPANESE("ja", "日本語"),
    RUSSIAN("ru", "Русский");

    companion object {
        fun fromTag(tag: String?): AppLanguage =
            entries.firstOrNull { it.tag == tag } ?: ENGLISH
    }
}

data class SelfTestReport(
    val completed: Boolean = false,
    val running: Boolean = false,
    val checkedAtMillis: Long = 0L,
    val ytDlpInitialized: Boolean = false,
    val ytDlpVersion: String = "",
    val ytDlpError: String? = null,
    val ffmpegFound: Boolean = false,
    val ffmpegPath: String = "",
    val ffmpegVersion: String = "",
    val hasLibassSubtitles: Boolean = false,
    val hasAssFilter: Boolean = false,
    val hasH264MediaCodec: Boolean = false,
    val hasLibx264: Boolean = false,
    val ffmpegError: String? = null,
    val rawDetails: String = "",
    val captionFontCheckDone: Boolean = false,
    val captionFontFound: Boolean = false,
    val captionFontDetail: String = ""
) {
    private val rawFontTestLine: String?
        get() = rawDetails.lineSequence()
            .firstOrNull { it.startsWith("CAPTION_FONT_TEST=") }
            ?.removePrefix("CAPTION_FONT_TEST=")

    val resolvedCaptionFontCheckDone: Boolean
        get() = captionFontCheckDone || rawFontTestLine != null

    val resolvedCaptionFontFound: Boolean
        get() = if (captionFontCheckDone) captionFontFound else rawFontTestLine?.startsWith("PASS|") == true

    val resolvedCaptionFontDetail: String
        get() = when {
            captionFontDetail.isNotBlank() -> captionFontDetail
            rawFontTestLine != null -> rawFontTestLine!!.substringAfter("|", rawFontTestLine!!)
            else -> "Not checked yet — run self-test"
        }

    val canUseFfmpegCaptions: Boolean
        get() = ffmpegFound && (hasLibassSubtitles || hasAssFilter)

    val recommendedRenderer: String
        get() = when {
            !ffmpegFound -> "Media3 Transformer fallback"
            canUseFfmpegCaptions && hasH264MediaCodec -> "FFmpeg + libass + MediaCodec"
            canUseFfmpegCaptions -> "FFmpeg + libass (software)"
            else -> "Media3 Transformer fallback (libass missing)"
        }
}

data class AppSettings(
    val firstRunComplete: Boolean = false,
    val primaryProvider: AiProvider = AiProvider.GEMINI,
    val modelIds: Map<AiProvider, String> = AiProvider.entries.associateWith { it.defaultModel },
    val apiKeys: Map<AiProvider, String> = emptyMap(),
    val spareGeminiKeys: String = "",
    val spareGroqKeys: String = "",
    val pexelsKey: String = "",
    val pixabayKey: String = "",
    val ollamaBaseUrl: String = "http://192.168.1.100:11434",
    val transcriptionEngine: TranscriptionEngine = TranscriptionEngine.GROQ_WHISPER,
    val chunkMinutes: Int = 20,
    val chunkOverlapSeconds: Int = 60,
    val videoEncoder: VideoEncoderMode = VideoEncoderMode.AUTO,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val appLanguage: AppLanguage = AppLanguage.ENGLISH,
    val dailyApiCap: Int = 0,
    val lastYtDlpUpdateCheckMillis: Long = 0L,
    val activeProfileId: Long = 1L
) {
    fun hasKeyFor(provider: AiProvider): Boolean {
        if (!provider.requiresKey) return ollamaBaseUrl.isNotBlank()
        return !apiKeys[provider].isNullOrBlank()
    }

    fun effectiveGroqKey(): String = allGroqKeys().firstOrNull().orEmpty()

    fun allGroqKeys(): List<String> = parseKeyPool(
        primary = apiKeys[AiProvider.GROQ],
        spareRaw = spareGroqKeys,
        wrongPrefixes = listOf("AIza", "AQ.", "sk-or-", "sk-ant-")
    )

    fun allGeminiKeys(): List<String> = parseKeyPool(
        primary = apiKeys[AiProvider.GEMINI],
        spareRaw = spareGeminiKeys,
        wrongPrefixes = listOf("gsk_", "sk-or-", "sk-ant-", "sk-proj-")
    )

    private fun parseKeyPool(
        primary: String?,
        spareRaw: String,
        wrongPrefixes: List<String>
    ): List<String> = buildList {
        val candidates = buildList {
            if (!primary.isNullOrBlank()) add(primary)
            addAll(spareRaw.split(Regex("[\\r\\n,;]+")))
        }
        for (raw in candidates) {
            val clean = raw.trim().trim('"', '\'').replace(Regex("[^\\x21-\\x7E]"), "")
            if (clean.length < 10) continue
            if (wrongPrefixes.any { clean.startsWith(it) }) continue
            if (clean !in this) add(clean)
        }
    }

    fun modelFor(provider: AiProvider): String =
        modelIds[provider]
            ?.replace(Regex("[^\\x21-\\x7E]"), "")
            ?.removePrefix("models/")
            ?.takeIf { it.isNotBlank() }
            ?: provider.defaultModel
}

sealed interface KeyTestResult {
    data object Testing : KeyTestResult
    data class Valid(val message: String, val models: List<String> = emptyList()) : KeyTestResult
    data class Invalid(val message: String) : KeyTestResult
}
