package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.data.model.AiProvider
import com.example.data.model.AppLanguage
import com.example.data.model.AppSettings
import com.example.data.model.KeyTestResult
import com.example.data.model.SelfTestReport
import com.example.data.model.ThemeMode
import com.example.data.model.TranscriptionEngine
import com.example.core.render.ThermalLevel
import com.example.core.render.ThermalSnapshot
import com.example.data.model.VideoEncoderMode
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    selfTestReport: SelfTestReport,
    keyTestResults: Map<AiProvider, KeyTestResult>,
    ytDlpUpdating: Boolean,
    ytDlpUpdateStatus: String?,
    thermalSnapshot: ThermalSnapshot = ThermalSnapshot(),
    onSetPrimaryProvider: (AiProvider) -> Unit,
    onSaveApiKey: (AiProvider, String) -> Unit,
    onSaveSpareGeminiKeys: (String) -> Unit,
    onSaveSpareGroqKeys: (String) -> Unit = {},
    onSavePexelsKey: (String) -> Unit,
    onSavePixabayKey: (String) -> Unit,
    onSaveModelId: (AiProvider, String) -> Unit,
    onSetTranscriptionEngine: (TranscriptionEngine) -> Unit,
    onSetChunkConfig: (Int, Int) -> Unit,
    onSetVideoEncoder: (VideoEncoderMode) -> Unit,
    onSetThermalGuard: (Boolean) -> Unit = {},
    onSetCoolRenderMode: (Boolean) -> Unit = {},
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetDailyApiCap: (Int) -> Unit,
    onTestKey: (AiProvider, String) -> Unit,
    onOpenSelfTest: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onClearSpace: ((String) -> Unit) -> Unit,
    channelProfiles: List<com.example.data.local.ChannelProfileEntity> = emptyList(),
    onAddProfile: (name: String, captionPreset: String, logoCorner: String) -> Unit = { _, _, _ -> },
    onSelectProfile: (Long) -> Unit = {},
    onDeleteProfile: (com.example.data.local.ChannelProfileEntity) -> Unit = {}
) {
    val context = LocalContext.current
    var geminiKeyDraft by remember(settings.apiKeys[AiProvider.GEMINI]) {
        mutableStateOf(settings.apiKeys[AiProvider.GEMINI].orEmpty())
    }
    var groqKeyDraft by remember(settings.apiKeys[AiProvider.GROQ]) {
        mutableStateOf(settings.apiKeys[AiProvider.GROQ].orEmpty())
    }
    var geminiModelDraft by remember(settings.modelIds[AiProvider.GEMINI]) {
        mutableStateOf(settings.modelFor(AiProvider.GEMINI))
    }
    var groqModelDraft by remember(settings.modelIds[AiProvider.GROQ]) {
        mutableStateOf(settings.modelFor(AiProvider.GROQ))
    }
    var showGeminiKey by remember { mutableStateOf(false) }
    var showGroqKey by remember { mutableStateOf(false) }
    var geminiSavedFeedback by remember { mutableStateOf<String?>(null) }
    var groqSavedFeedback by remember { mutableStateOf<String?>(null) }
    var spareGeminiDraft by remember(settings.spareGeminiKeys) { mutableStateOf(settings.spareGeminiKeys) }
    var spareGroqDraft by remember(settings.spareGroqKeys) { mutableStateOf(settings.spareGroqKeys) }
    var pexelsDraft by remember(settings.pexelsKey) { mutableStateOf(settings.pexelsKey) }
    var pixabayDraft by remember(settings.pixabayKey) { mutableStateOf(settings.pixabayKey) }
    var dailyCapDraft by remember(settings.dailyApiCap) {
        mutableStateOf(if (settings.dailyApiCap > 0) settings.dailyApiCap.toString() else "")
    }
    var chunkMinutesSlider by remember(settings.chunkMinutes) { mutableFloatStateOf(settings.chunkMinutes.toFloat()) }
    var overlapSlider by remember(settings.chunkOverlapSeconds) { mutableFloatStateOf(settings.chunkOverlapSeconds.toFloat()) }
    var clearSpaceMessage by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineLarge,
            modifier = Modifier.padding(top = 4.dp)
        )

        // Engine Self-Test & yt-dlp update card
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenSelfTest() }
                .testTag("settings_open_self_test_card"),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Filled.Memory,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.settings_self_test),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (selfTestReport.completed) selfTestReport.recommendedRenderer
                                else "Tap to check bundled FFmpeg & libass (local video mode)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = "Open self-test screen"
                    )
                }
            }
        }

        // AI Keys (Gemini & Groq only) + Quick Model Selectors
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("API keys & models", style = MaterialTheme.typography.titleMedium)
                }

                Text(
                    text = "Only Gemini and Groq are enabled. Save your keys below, then pick which model to use for transcription and ranking.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Gemini key + Save + Model selector
                ProviderKeyAndModelBlock(
                    provider = AiProvider.GEMINI,
                    keyValue = geminiKeyDraft,
                    onKeyValueChange = {
                        geminiKeyDraft = it
                        geminiSavedFeedback = null
                    },
                    showKey = showGeminiKey,
                    onToggleShowKey = { showGeminiKey = !showGeminiKey },
                    isSaved = settings.hasKeyFor(AiProvider.GEMINI) &&
                        geminiKeyDraft.trim() == settings.apiKeys[AiProvider.GEMINI].orEmpty().trim(),
                    hasUnsavedChanges = geminiKeyDraft.trim() != settings.apiKeys[AiProvider.GEMINI].orEmpty().trim(),
                    savedFeedback = geminiSavedFeedback,
                    selectedModel = geminiModelDraft,
                    onModelChange = { geminiModelDraft = it },
                    onPickModel = { id ->
                        geminiModelDraft = id
                        onSaveModelId(AiProvider.GEMINI, id)
                    },
                    testResult = keyTestResults[AiProvider.GEMINI],
                    onSaveKey = {
                        val trimmed = geminiKeyDraft.trim()
                        onSaveApiKey(AiProvider.GEMINI, trimmed)
                        onSaveModelId(AiProvider.GEMINI, geminiModelDraft)
                        geminiSavedFeedback = if (trimmed.isNotEmpty()) {
                            "Gemini key saved securely."
                        } else {
                            "Gemini key cleared."
                        }
                    },
                    onTestKey = { onTestKey(AiProvider.GEMINI, geminiKeyDraft) },
                    onOpenKeyPage = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AiProvider.GEMINI.keyUrl)))
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Groq key + Save + Model selector
                ProviderKeyAndModelBlock(
                    provider = AiProvider.GROQ,
                    keyValue = groqKeyDraft,
                    onKeyValueChange = {
                        groqKeyDraft = it
                        groqSavedFeedback = null
                    },
                    showKey = showGroqKey,
                    onToggleShowKey = { showGroqKey = !showGroqKey },
                    isSaved = settings.hasKeyFor(AiProvider.GROQ) &&
                        groqKeyDraft.trim() == settings.apiKeys[AiProvider.GROQ].orEmpty().trim(),
                    hasUnsavedChanges = groqKeyDraft.trim() != settings.apiKeys[AiProvider.GROQ].orEmpty().trim(),
                    savedFeedback = groqSavedFeedback,
                    selectedModel = groqModelDraft,
                    onModelChange = { groqModelDraft = it },
                    onPickModel = { id ->
                        groqModelDraft = id
                        onSaveModelId(AiProvider.GROQ, id)
                    },
                    testResult = keyTestResults[AiProvider.GROQ],
                    onSaveKey = {
                        val trimmed = groqKeyDraft.trim()
                        onSaveApiKey(AiProvider.GROQ, trimmed)
                        onSaveModelId(AiProvider.GROQ, groqModelDraft)
                        groqSavedFeedback = if (trimmed.isNotEmpty()) {
                            "Groq key saved securely."
                        } else {
                            "Groq key cleared."
                        }
                    },
                    onTestKey = { onTestKey(AiProvider.GROQ, groqKeyDraft) },
                    onOpenKeyPage = {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AiProvider.GROQ.keyUrl)))
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Section 1: Transcription models
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "1. Transcription models",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.transcriptionEngine == TranscriptionEngine.GEMINI_AUDIO,
                            onClick = { onSetTranscriptionEngine(TranscriptionEngine.GEMINI_AUDIO) },
                            label = { Text("1. Gemini audio") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_transcription_gemini_audio")
                        )
                        FilterChip(
                            selected = settings.transcriptionEngine == TranscriptionEngine.GROQ_WHISPER,
                            onClick = { onSetTranscriptionEngine(TranscriptionEngine.GROQ_WHISPER) },
                            label = { Text("2. Groq audio") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_transcription_groq_audio")
                        )
                    }
                    Text(
                        text = settings.transcriptionEngine.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Section 2: Ranking models
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "2. Ranking models",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.primaryProvider == AiProvider.GEMINI,
                            onClick = { onSetPrimaryProvider(AiProvider.GEMINI) },
                            label = { Text("1. Gemini") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_ranking_gemini")
                        )
                        FilterChip(
                            selected = settings.primaryProvider == AiProvider.GROQ,
                            onClick = { onSetPrimaryProvider(AiProvider.GROQ) },
                            label = { Text("2. Groq") },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("settings_ranking_groq")
                        )
                    }
                    Text(
                        text = "If the selected ranking model hits a limit or error, ClipMint automatically tries your other saved key.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                OutlinedTextField(
                    value = spareGeminiDraft,
                    onValueChange = { spareGeminiDraft = it },
                    label = { Text("Spare Gemini keys (optional, one per line)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_spare_gemini_keys_input")
                )
                TextButton(
                    onClick = { onSaveSpareGeminiKeys(spareGeminiDraft) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_save_spare_gemini_keys_button")
                ) {
                    Text("Save spare Gemini keys")
                }

                OutlinedTextField(
                    value = spareGroqDraft,
                    onValueChange = { spareGroqDraft = it },
                    label = { Text("Spare Groq keys (optional, one per line)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_spare_groq_keys_input")
                )
                TextButton(
                    onClick = { onSaveSpareGroqKeys(spareGroqDraft) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_save_spare_groq_keys_button")
                ) {
                    Text("Save spare Groq keys")
                }

                OutlinedTextField(
                    value = dailyCapDraft,
                    onValueChange = { dailyCapDraft = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Daily API call cap (0 = unlimited)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = { onSetDailyApiCap(dailyCapDraft.toIntOrNull() ?: 0) }) {
                            Text("Set")
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Stock B-roll keys
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("B-roll keys (optional)", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = pexelsDraft,
                    onValueChange = { pexelsDraft = it },
                    label = { Text("Pexels API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = { onSavePexelsKey(pexelsDraft) }) { Text("Save") }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = pixabayDraft,
                    onValueChange = { pixabayDraft = it },
                    label = { Text("Pixabay API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    trailingIcon = {
                        TextButton(onClick = { onSavePixabayKey(pixabayDraft) }) { Text("Save") }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Transcription, Chunking & Encoder
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Processing & encoding", style = MaterialTheme.typography.titleMedium)

                Text(
                    text = "Ranking chunk length: ${chunkMinutesSlider.roundToInt()} min",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = chunkMinutesSlider,
                    onValueChange = { chunkMinutesSlider = it },
                    valueRange = 3f..60f,
                    onValueChangeFinished = {
                        onSetChunkConfig(chunkMinutesSlider.roundToInt(), overlapSlider.roundToInt())
                    }
                )

                Text(
                    text = "Chunk overlap: ${overlapSlider.roundToInt()} s",
                    style = MaterialTheme.typography.bodyMedium
                )
                Slider(
                    value = overlapSlider,
                    onValueChange = { overlapSlider = it },
                    valueRange = 0f..180f,
                    onValueChangeFinished = {
                        onSetChunkConfig(chunkMinutesSlider.roundToInt(), overlapSlider.roundToInt())
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Video encoder", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoEncoderMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.videoEncoder == mode,
                            onClick = { onSetVideoEncoder(mode) },
                            label = { Text(mode.label) }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Thermal guard & low-CPU render", style = MaterialTheme.typography.titleSmall)
                val thermalColor = when (thermalSnapshot.level) {
                    ThermalLevel.COOL -> StatusOk
                    ThermalLevel.WARM -> StatusWarn
                    ThermalLevel.HOT, ThermalLevel.CRITICAL -> StatusErr
                }
                Text(
                    text = "Device status: ${thermalSnapshot.summary}",
                    style = MaterialTheme.typography.bodySmall,
                    color = thermalColor
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Thermal guard", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Monitors temperature & RAM, pauses between clips to cool down and prevent sudden app close.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = settings.thermalGuardEnabled,
                        onCheckedChange = onSetThermalGuard,
                        modifier = Modifier.testTag("settings_thermal_guard_switch")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text("Cool render mode (low CPU & RAM)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "Caps FFmpeg to 2 cores max (1 filter thread), lowers x264 memory buffers, and uses safe 720p when hot or low on RAM.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    androidx.compose.material3.Switch(
                        checked = settings.coolRenderMode,
                        onCheckedChange = onSetCoolRenderMode,
                        modifier = Modifier.testTag("settings_cool_render_switch")
                    )
                }
            }
        }

        // Theme & Language
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Appearance & language", style = MaterialTheme.typography.titleMedium)
                }

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = settings.themeMode == mode,
                            onClick = { onSetThemeMode(mode) },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("settings_theme_${mode.id}")
                        )
                    }
                }

                Text("Interface language", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AppLanguage.entries.forEach { lang ->
                        FilterChip(
                            selected = settings.appLanguage == lang,
                            onClick = { onSetLanguage(lang) },
                            label = { Text(lang.displayName, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
        }

        // Channel Profiles ("Copy the look" defaults)
        var newProfileName by remember { mutableStateOf("") }
        var newProfilePreset by remember { mutableStateOf("bold") }
        var newProfileCorner by remember { mutableStateOf("top_right") }

        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Channel profiles", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Save caption style & watermark corner presets per channel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (channelProfiles.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        channelProfiles.forEach { profile ->
                            val active = profile.id == settings.activeProfileId
                            FilterChip(
                                selected = active,
                                onClick = { onSelectProfile(profile.id) },
                                label = { Text("${profile.name} (${profile.defaultCaptionPreset})") },
                                trailingIcon = {
                                    TextButton(
                                        onClick = { onDeleteProfile(profile) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Text("×", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = newProfileName,
                    onValueChange = { newProfileName = it.take(40) },
                    label = { Text("New channel name") },
                    placeholder = { Text("e.g. Gaming Shorts, Podcast Clips") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("settings_profile_name_input")
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("bold", "punch", "clean", "comic").forEach { preset ->
                        FilterChip(
                            selected = newProfilePreset == preset,
                            onClick = { newProfilePreset = preset },
                            label = { Text(preset.replaceFirstChar { it.uppercase() }) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        "top_left" to "Top L",
                        "top_right" to "Top R",
                        "bottom_left" to "Bot L",
                        "bottom_right" to "Bot R"
                    ).forEach { (id, lbl) ->
                        FilterChip(
                            selected = newProfileCorner == id,
                            onClick = { newProfileCorner = id },
                            label = { Text(lbl) }
                        )
                    }
                }
                OutlinedButton(
                    onClick = {
                        if (newProfileName.isNotBlank()) {
                            onAddProfile(newProfileName, newProfilePreset, newProfileCorner)
                            newProfileName = ""
                        }
                    },
                    enabled = newProfileName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("settings_add_profile_button")
                ) {
                    Text("Save channel profile")
                }
            }
        }

        // Storage cleanup
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Storage & cleanup", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Working folder: Android/media/com.aistudio.clipmint.vxrkqz/",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Source videos, .SRT/.VTT subtitles, audio chunks, and temp renders live in Android/media so Android 10+ File Managers can delete old files directly—no Shizuku needed. Sound effects, reactions, music, Pexels/Pixabay B-roll, saved clips, and transcripts are kept safe. Deleting a run's source video prevents re-rendering edits for that old run.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedButton(
                    onClick = {
                        onClearSpace { msg -> clearSpaceMessage = msg }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("settings_clear_space_button")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Clear used videos, .SRT & temp files")
                }
                clearSpaceMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Privacy & About
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("Privacy", style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = stringResource(R.string.settings_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.titleMedium)
                }
                Text(
                    text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.settings_about_mit),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(12.dp))
    }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProviderKeyAndModelBlock(
    provider: AiProvider,
    keyValue: String,
    onKeyValueChange: (String) -> Unit,
    showKey: Boolean,
    onToggleShowKey: () -> Unit,
    isSaved: Boolean,
    hasUnsavedChanges: Boolean,
    savedFeedback: String?,
    selectedModel: String,
    onModelChange: (String) -> Unit,
    onPickModel: (String) -> Unit,
    testResult: KeyTestResult?,
    onSaveKey: () -> Unit,
    onTestKey: () -> Unit,
    onOpenKeyPage: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${provider.displayName} (${provider.tierLabel})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onOpenKeyPage,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.get_a_key))
                Spacer(Modifier.width(4.dp))
                Icon(
                    Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = "Get ${provider.displayName} key",
                    modifier = Modifier.size(15.dp)
                )
            }
        }

        OutlinedTextField(
            value = keyValue,
            onValueChange = onKeyValueChange,
            label = {
                Text(
                    if (provider == AiProvider.GEMINI) "Gemini API key"
                    else "Groq API key (gsk_...)"
                )
            },
            trailingIcon = {
                IconButton(onClick = onToggleShowKey) {
                    Icon(
                        imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = "Toggle ${provider.displayName} key visibility"
                    )
                }
            },
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_${provider.id}_key_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onSaveKey,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("settings_save_${provider.id}_key_button")
            ) {
                Text(
                    if (isSaved && !hasUnsavedChanges) "Saved ✓"
                    else "Save ${provider.id.replaceFirstChar { it.uppercase() }} key"
                )
            }
            OutlinedButton(
                onClick = onTestKey,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("settings_test_${provider.id}_key_button")
            ) {
                Text("Test")
            }
        }

        when {
            savedFeedback != null -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusOk, modifier = Modifier.size(16.dp))
                    Text(savedFeedback, style = MaterialTheme.typography.bodySmall, color = StatusOk)
                }
            }
            hasUnsavedChanges -> {
                Text(
                    text = "Unsaved changes — tap Save above to keep this key.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            isSaved -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusOk, modifier = Modifier.size(16.dp))
                    Text(
                        text = "${provider.displayName} key saved (encrypted on device).",
                        style = MaterialTheme.typography.bodySmall,
                        color = StatusOk
                    )
                }
            }
        }

        when (testResult) {
            is KeyTestResult.Testing -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text("Testing ${provider.displayName}...", style = MaterialTheme.typography.bodySmall)
                }
            }
            is KeyTestResult.Valid -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusOk, modifier = Modifier.size(16.dp))
                    Text(testResult.message, style = MaterialTheme.typography.bodySmall, color = StatusOk)
                }
            }
            is KeyTestResult.Invalid -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Filled.Error, contentDescription = null, tint = StatusErr, modifier = Modifier.size(16.dp))
                    Text(testResult.message, style = MaterialTheme.typography.bodySmall, color = StatusErr)
                }
            }
            null -> Unit
        }

        val liveModels = (testResult as? KeyTestResult.Valid)?.models.orEmpty()
        val modelChoices = (provider.suggestedModels + liveModels).distinct().take(10)

        Text(
            text = "${provider.displayName} model",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            modelChoices.forEach { id ->
                FilterChip(
                    selected = selectedModel == id,
                    onClick = { onPickModel(id) },
                    label = { Text(id, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("settings_${provider.id}_model_chip_$id")
                )
            }
        }
        OutlinedTextField(
            value = selectedModel,
            onValueChange = onModelChange,
            label = { Text("Custom model ID (optional)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("settings_${provider.id}_model_input")
        )
    }
}

