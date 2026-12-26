package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.crypto.KeystoreCrypto
import com.example.data.model.AiProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AppSettings
import com.example.data.model.SelfTestReport
import com.example.data.model.ThemeMode
import com.example.data.model.TranscriptionEngine
import com.example.data.model.VideoEncoderMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.clipMintDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "clipmint_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val FIRST_RUN_COMPLETE = booleanPreferencesKey("first_run_complete")
        val PRIMARY_PROVIDER = stringPreferencesKey("primary_provider")
        val TRANSCRIPTION_ENGINE = stringPreferencesKey("transcription_engine")
        val CHUNK_MINUTES = intPreferencesKey("chunk_minutes")
        val CHUNK_OVERLAP_SEC = intPreferencesKey("chunk_overlap_sec")
        val VIDEO_ENCODER = stringPreferencesKey("video_encoder")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val DAILY_API_CAP = intPreferencesKey("daily_api_cap")
        val LAST_YTDLP_CHECK = longPreferencesKey("last_ytdlp_check")
        val ACTIVE_PROFILE_ID = longPreferencesKey("active_profile_id")
        val THERMAL_GUARD_ENABLED = booleanPreferencesKey("thermal_guard_enabled")
        val COOL_RENDER_MODE = booleanPreferencesKey("cool_render_mode")

        // Encrypted API keys
        val ENC_SPARE_GEMINI = stringPreferencesKey("enc_spare_gemini")
        val ENC_SPARE_GROQ = stringPreferencesKey("enc_spare_groq")
        val ENC_PEXELS_KEY = stringPreferencesKey("enc_pexels_key")
        val ENC_PIXABAY_KEY = stringPreferencesKey("enc_pixabay_key")

        // Cached self-test fields
        val ST_COMPLETED = booleanPreferencesKey("st_completed")
        val ST_CHECKED_AT = longPreferencesKey("st_checked_at")
        val ST_YTDLP_OK = booleanPreferencesKey("st_ytdlp_ok")
        val ST_YTDLP_VER = stringPreferencesKey("st_ytdlp_ver")
        val ST_YTDLP_ERR = stringPreferencesKey("st_ytdlp_err")
        val ST_FFMPEG_OK = booleanPreferencesKey("st_ffmpeg_ok")
        val ST_FFMPEG_PATH = stringPreferencesKey("st_ffmpeg_path")
        val ST_FFMPEG_VER = stringPreferencesKey("st_ffmpeg_ver")
        val ST_HAS_SUBTITLES = booleanPreferencesKey("st_has_subtitles")
        val ST_HAS_ASS = booleanPreferencesKey("st_has_ass")
        val ST_HAS_MEDIACODEC = booleanPreferencesKey("st_has_mediacodec")
        val ST_HAS_LIBX264 = booleanPreferencesKey("st_has_libx264")
        val ST_FFMPEG_ERR = stringPreferencesKey("st_ffmpeg_err")
        val ST_RAW = stringPreferencesKey("st_raw")

        fun encApiKey(provider: AiProvider) = stringPreferencesKey("enc_key_${provider.id}")
        fun modelId(provider: AiProvider) = stringPreferencesKey("model_${provider.id}")
    }

    val settingsFlow: Flow<AppSettings> = context.clipMintDataStore.data.map { prefs ->
        val apiKeys = buildMap {
            AiProvider.entries.forEach { provider ->
                val enc = prefs[Keys.encApiKey(provider)].orEmpty()
                val dec = KeystoreCrypto.decrypt(enc)
                if (dec.isNotBlank()) put(provider, dec)
            }
        }
        val modelIds = AiProvider.entries.associateWith { provider ->
            AiProvider.normalizeModelId(provider, prefs[Keys.modelId(provider)])
        }
        AppSettings(
            firstRunComplete = prefs[Keys.FIRST_RUN_COMPLETE] ?: false,
            primaryProvider = AiProvider.fromId(prefs[Keys.PRIMARY_PROVIDER]),
            modelIds = modelIds,
            apiKeys = apiKeys,
            spareGeminiKeys = KeystoreCrypto.decrypt(prefs[Keys.ENC_SPARE_GEMINI].orEmpty()),
            spareGroqKeys = KeystoreCrypto.decrypt(prefs[Keys.ENC_SPARE_GROQ].orEmpty()),
            pexelsKey = KeystoreCrypto.decrypt(prefs[Keys.ENC_PEXELS_KEY].orEmpty()),
            pixabayKey = KeystoreCrypto.decrypt(prefs[Keys.ENC_PIXABAY_KEY].orEmpty()),
            transcriptionEngine = TranscriptionEngine.fromId(prefs[Keys.TRANSCRIPTION_ENGINE]),
            chunkMinutes = (prefs[Keys.CHUNK_MINUTES] ?: 20).coerceIn(3, 60),
            chunkOverlapSeconds = (prefs[Keys.CHUNK_OVERLAP_SEC] ?: 60).coerceIn(0, 180),
            videoEncoder = VideoEncoderMode.fromId(prefs[Keys.VIDEO_ENCODER]),
            themeMode = ThemeMode.fromId(prefs[Keys.THEME_MODE]),
            appLanguage = AppLanguage.fromTag(prefs[Keys.APP_LANGUAGE]),
            dailyApiCap = prefs[Keys.DAILY_API_CAP] ?: 0,
            lastYtDlpUpdateCheckMillis = prefs[Keys.LAST_YTDLP_CHECK] ?: 0L,
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID] ?: 1L,
            thermalGuardEnabled = prefs[Keys.THERMAL_GUARD_ENABLED] ?: true,
            coolRenderMode = prefs[Keys.COOL_RENDER_MODE] ?: true
        )
    }

    val selfTestReportFlow: Flow<SelfTestReport> = context.clipMintDataStore.data.map { prefs ->
        SelfTestReport(
            completed = prefs[Keys.ST_COMPLETED] ?: false,
            checkedAtMillis = prefs[Keys.ST_CHECKED_AT] ?: 0L,
            ytDlpInitialized = prefs[Keys.ST_YTDLP_OK] ?: false,
            ytDlpVersion = prefs[Keys.ST_YTDLP_VER].orEmpty(),
            ytDlpError = prefs[Keys.ST_YTDLP_ERR]?.takeIf { it.isNotBlank() },
            ffmpegFound = prefs[Keys.ST_FFMPEG_OK] ?: false,
            ffmpegPath = prefs[Keys.ST_FFMPEG_PATH].orEmpty(),
            ffmpegVersion = prefs[Keys.ST_FFMPEG_VER].orEmpty(),
            hasLibassSubtitles = prefs[Keys.ST_HAS_SUBTITLES] ?: false,
            hasAssFilter = prefs[Keys.ST_HAS_ASS] ?: false,
            hasH264MediaCodec = prefs[Keys.ST_HAS_MEDIACODEC] ?: false,
            hasLibx264 = prefs[Keys.ST_HAS_LIBX264] ?: false,
            ffmpegError = prefs[Keys.ST_FFMPEG_ERR]?.takeIf { it.isNotBlank() },
            rawDetails = prefs[Keys.ST_RAW].orEmpty()
        )
    }

    suspend fun completeFirstRun(
        provider: AiProvider,
        primaryKey: String,
        groqKey: String
    ) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.PRIMARY_PROVIDER] = provider.id
            if (primaryKey.isNotBlank()) {
                prefs[Keys.encApiKey(provider)] = KeystoreCrypto.encrypt(primaryKey.trim())
            }
            if (groqKey.isNotBlank()) {
                prefs[Keys.encApiKey(AiProvider.GROQ)] = KeystoreCrypto.encrypt(groqKey.trim())
                prefs[Keys.TRANSCRIPTION_ENGINE] = TranscriptionEngine.GROQ_WHISPER.id
            } else if (provider == AiProvider.GEMINI && primaryKey.isNotBlank()) {
                prefs[Keys.TRANSCRIPTION_ENGINE] = TranscriptionEngine.GEMINI_AUDIO.id
            }
            prefs[Keys.FIRST_RUN_COMPLETE] = true
        }
    }

    suspend fun skipFirstRun() {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.FIRST_RUN_COMPLETE] = true
        }
    }

    suspend fun savePrimaryProvider(provider: AiProvider) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.PRIMARY_PROVIDER] = provider.id
        }
    }

    suspend fun saveApiKey(provider: AiProvider, rawKey: String) {
        context.clipMintDataStore.edit { prefs ->
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) {
                prefs.remove(Keys.encApiKey(provider))
            } else {
                prefs[Keys.encApiKey(provider)] = KeystoreCrypto.encrypt(trimmed)
            }
        }
    }

    suspend fun saveSpareGeminiKeys(rawLines: String) {
        context.clipMintDataStore.edit { prefs ->
            if (rawLines.isBlank()) {
                prefs.remove(Keys.ENC_SPARE_GEMINI)
            } else {
                prefs[Keys.ENC_SPARE_GEMINI] = KeystoreCrypto.encrypt(rawLines.trim())
            }
        }
    }

    suspend fun saveSpareGroqKeys(rawLines: String) {
        context.clipMintDataStore.edit { prefs ->
            if (rawLines.isBlank()) {
                prefs.remove(Keys.ENC_SPARE_GROQ)
            } else {
                prefs[Keys.ENC_SPARE_GROQ] = KeystoreCrypto.encrypt(rawLines.trim())
            }
        }
    }

    suspend fun savePexelsKey(rawKey: String) {
        context.clipMintDataStore.edit { prefs ->
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) prefs.remove(Keys.ENC_PEXELS_KEY)
            else prefs[Keys.ENC_PEXELS_KEY] = KeystoreCrypto.encrypt(trimmed)
        }
    }

    suspend fun savePixabayKey(rawKey: String) {
        context.clipMintDataStore.edit { prefs ->
            val trimmed = rawKey.trim()
            if (trimmed.isEmpty()) prefs.remove(Keys.ENC_PIXABAY_KEY)
            else prefs[Keys.ENC_PIXABAY_KEY] = KeystoreCrypto.encrypt(trimmed)
        }
    }

    suspend fun saveModelId(provider: AiProvider, modelId: String) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.modelId(provider)] = AiProvider.normalizeModelId(provider, modelId)
        }
    }

    suspend fun saveTranscriptionEngine(engine: TranscriptionEngine) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.TRANSCRIPTION_ENGINE] = engine.id
        }
    }

    suspend fun saveChunkConfig(chunkMinutes: Int, overlapSeconds: Int) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.CHUNK_MINUTES] = chunkMinutes.coerceIn(3, 60)
            prefs[Keys.CHUNK_OVERLAP_SEC] = overlapSeconds.coerceIn(0, 180)
        }
    }

    suspend fun saveVideoEncoder(mode: VideoEncoderMode) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.VIDEO_ENCODER] = mode.id
        }
    }

    suspend fun saveThemeMode(mode: ThemeMode) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.id
        }
    }

    suspend fun saveLanguage(language: AppLanguage) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.APP_LANGUAGE] = language.tag
        }
    }

    suspend fun saveDailyApiCap(cap: Int) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.DAILY_API_CAP] = cap.coerceAtLeast(0)
        }
    }

    suspend fun saveThermalGuard(enabled: Boolean) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.THERMAL_GUARD_ENABLED] = enabled
        }
    }

    suspend fun saveCoolRenderMode(enabled: Boolean) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.COOL_RENDER_MODE] = enabled
        }
    }

    suspend fun saveSelfTestReport(report: SelfTestReport) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.ST_COMPLETED] = report.completed
            prefs[Keys.ST_CHECKED_AT] = report.checkedAtMillis
            prefs[Keys.ST_YTDLP_OK] = report.ytDlpInitialized
            prefs[Keys.ST_YTDLP_VER] = report.ytDlpVersion
            prefs[Keys.ST_YTDLP_ERR] = report.ytDlpError.orEmpty()
            prefs[Keys.ST_FFMPEG_OK] = report.ffmpegFound
            prefs[Keys.ST_FFMPEG_PATH] = report.ffmpegPath
            prefs[Keys.ST_FFMPEG_VER] = report.ffmpegVersion
            prefs[Keys.ST_HAS_SUBTITLES] = report.hasLibassSubtitles
            prefs[Keys.ST_HAS_ASS] = report.hasAssFilter
            prefs[Keys.ST_HAS_MEDIACODEC] = report.hasH264MediaCodec
            prefs[Keys.ST_HAS_LIBX264] = report.hasLibx264
            prefs[Keys.ST_FFMPEG_ERR] = report.ffmpegError.orEmpty()
            prefs[Keys.ST_RAW] = report.rawDetails.take(12000)
        }
    }

    suspend fun markYtDlpUpdateChecked(timestampMillis: Long = System.currentTimeMillis()) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.LAST_YTDLP_CHECK] = timestampMillis
        }
    }

    suspend fun saveActiveProfileId(profileId: Long) {
        context.clipMintDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_PROFILE_ID] = profileId
        }
    }
}
