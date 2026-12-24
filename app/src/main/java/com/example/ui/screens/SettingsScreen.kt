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
import com.example.data.model.VideoEncoderMode
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AppSettings,
    selfTestReport: SelfTestReport,
    keyTestResults: Map<AiProvider, KeyTestResult>,
    ytDlpUpdating: Boolean,
    ytDlpUpdateStatus: String?,
    onSetPrimaryProvider: (AiProvider) -> Unit,
    onSaveApiKey: (AiProvider, String) -> Unit,
    onSaveSpareGeminiKeys: (String) -> Unit,
    onSaveSpareGroqKeys: (String) -> Unit = {},
    onSavePexelsKey: (String) -> Unit,
    onSavePixabayKey: (String) -> Unit,
    onSaveModelId: (AiProvider, String) -> Unit,
    onSaveOllamaUrl: (String) -> Unit,
    onSetTranscriptionEngine: (TranscriptionEngine) -> Unit,
    onSetChunkConfig: (Int, Int) -> Unit,
    onSetVideoEncoder: (VideoEncoderMode) -> Unit,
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
    var editingProvider by remember(settings.primaryProvider) { mutableStateOf(settings.primaryProvider) }
    var keyDraft by remember(editingProvider, settings.apiKeys[editingProvider]) {
        mutableStateOf(settings.apiKeys[editingProvider].orEmpty())
    }
    var modelDraft by remember(editingProvider, settings.modelIds[editingProvider]) {
        mutableStateOf(settings.modelFor(editingProvider))
    }
    var showKey by remember { mutableStateOf(false) }
    var spareGeminiDraft by remember(settings.spareGeminiKeys) { mutableStateOf(settings.spareGeminiKeys) }
    var spareGroqDraft by remember(settings.spareGroqKeys) { mutableStateOf(settings.spareGroqKeys) }
    var ollamaDraft by remember(settings.ollamaBaseUrl) { mutableStateOf(settings.ollamaBaseUrl) }
    var pexelsDraft by remember(settings.pexelsKey) { mutableStateOf(settings.pexelsKey) }
    var pixabayDraft by remember(settings.pixabayKey) { mutableStateOf(settings.pixabayKey) }
    var dailyCapDraft by remember(settings.dailyApiCap) {
        mutableStateOf(if (settings.dailyApiCap > 0) settings.dailyApiCap.toString() else "")
    }
    var chunkMinutesSlider by remember(settings.chunkMinutes) { mutableFloatStateOf(settings.chunkMinutes.toFloat()) }
    var overlapSlider by remember(settings.chunkOverlapSeconds) { mutableFloatStateOf(settings.chunkOverlapSeconds.toFloat()) }
    var clearSpaceMessage by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(editingProvider) {
        keyDraft = settings.apiKeys[editingProvider].orEmpty()
        modelDraft = settings.modelFor(editingProvider)
    }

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
                                else "Tap to check FFmpeg, libass & yt-dlp",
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

                OutlinedButton(
                    onClick = onUpdateYtDlp,
                    enabled = !ytDlpUpdating,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("settings_update_ytdlp_button")
                ) {
                    if (ytDlpUpdating) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.settings_update_ytdlp))
                }

                ytDlpUpdateStatus?.let {
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // AI Provider & Encrypted Keys
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text("AI providers & encrypted keys", style = MaterialTheme.typography.titleMedium)
                }

                Text(
                    text = "Primary provider (fallback order: Gemini → Groq → OpenRouter → Ollama → OpenAI → Claude).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiProvider.entries.forEach { provider ->
                        val configured = settings.hasKeyFor(provider)
                        FilterChip(
                            selected = editingProvider == provider,
                            onClick = {
                                editingProvider = provider
                                onSetPrimaryProvider(provider)
                            },
                            label = {
                                Text(if (configured) "${provider.displayName.substringBefore(" ")} ✓" else provider.displayName.substringBefore(" "))
                            },
                            modifier = Modifier.testTag("settings_provider_chip_${provider.id}")
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${editingProvider.displayName} (${editingProvider.tierLabel})",
                        style = MaterialTheme.typography.titleSmall
                    )
                    TextButton(onClick = {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(editingProvider.keyUrl))
                        )
                    }) {
                        Text(stringResource(R.string.get_a_key))
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(15.dp))
                    }
                }

                if (editingProvider == AiProvider.OLLAMA) {
                    OutlinedTextField(
                        value = ollamaDraft,
                        onValueChange = { ollamaDraft = it },
                        label = { Text("Ollama server address (LAN)") },
                        placeholder = { Text("http://192.168.1.100:11434") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("API key (encrypted with Keystore)") },
                        trailingIcon = {
                            IconButton(onClick = { showKey = !showKey }) {
                                Icon(
                                    imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                    contentDescription = "Toggle key visibility"
                                )
                            }
                        },
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_api_key_input")
                    )
                }

                OutlinedTextField(
                    value = modelDraft,
                    onValueChange = { modelDraft = it },
                    label = { Text("Model ID") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_model_id_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            if (editingProvider == AiProvider.OLLAMA) {
                                onSaveOllamaUrl(ollamaDraft)
                            } else {
                                onSaveApiKey(editingProvider, keyDraft)
                            }
                            onSaveModelId(editingProvider, modelDraft)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_save_provider_button")
                    ) {
                        Text("Save")
                    }
                    OutlinedButton(
                        onClick = {
                            if (editingProvider == AiProvider.OLLAMA) {
                                onSaveOllamaUrl(ollamaDraft)
                            }
                            onTestKey(editingProvider, keyDraft)
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("settings_test_key_button")
                    ) {
                        Text("Test key")
                    }
                }

                // Key test result & fetched models quick chips
                when (val result = keyTestResults[editingProvider]) {
                    is KeyTestResult.Testing -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Text("Testing connection...", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    is KeyTestResult.Valid -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusOk, modifier = Modifier.size(18.dp))
                            Text(result.message, style = MaterialTheme.typography.bodySmall, color = StatusOk)
                        }
                        if (result.models.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                result.models.take(8).forEach { id ->
                                    FilterChip(
                                        selected = modelDraft == id,
                                        onClick = {
                                            modelDraft = id
                                            onSaveModelId(editingProvider, id)
                                        },
                                        label = { Text(id, style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }
                        }
                    }
                    is KeyTestResult.Invalid -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Error, contentDescription = null, tint = StatusErr, modifier = Modifier.size(18.dp))
                            Text(result.message, style = MaterialTheme.typography.bodySmall, color = StatusErr)
                        }
                    }
                    null -> Unit
                }

                if (editingProvider == AiProvider.GEMINI) {
                    OutlinedTextField(
                        value = spareGeminiDraft,
                        onValueChange = { spareGeminiDraft = it },
                        label = { Text("Spare Gemini keys (one per line)") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_spare_gemini_keys_input")
                    )
                    TextButton(
                        onClick = { onSaveSpareGeminiKeys(spareGeminiDraft) },
                        modifier = Modifier.testTag("settings_save_spare_gemini_keys_button")
                    ) {
                        Text("Save spare Gemini keys")
                    }
                }

                if (editingProvider == AiProvider.GROQ) {
                    OutlinedTextField(
                        value = spareGroqDraft,
                        onValueChange = { spareGroqDraft = it },
                        label = { Text("Spare Groq Whisper keys (one per line)") },
                        supportingText = {
                            Text("Auto-rotates on rate limit, then falls back to your Gemini keys (primary + spare).")
                        },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_spare_groq_keys_input")
                    )
                    TextButton(
                        onClick = { onSaveSpareGroqKeys(spareGroqDraft) },
                        modifier = Modifier.testTag("settings_save_spare_groq_keys_button")
                    ) {
                        Text("Save spare Groq keys")
                    }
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

                Text("Transcription engine", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TranscriptionEngine.entries.forEach { engine ->
                        FilterChip(
                            selected = settings.transcriptionEngine == engine,
                            onClick = { onSetTranscriptionEngine(engine) },
                            label = { Text(engine.label) }
                        )
                    }
                }
                Text(
                    text = settings.transcriptionEngine.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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
                    Text("Clear space (keep clips & transcripts)")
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
