package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Cookie
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.media.SourceDownloader
import com.example.core.render.MediaLibraryManager
import com.example.data.local.ClipRunEntity
import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import com.example.data.model.ChannelVideoItem
import com.example.data.model.ClipEditOptions
import com.example.data.model.PipelineProgressUi
import com.example.data.model.SelfTestReport
import com.example.data.model.SpokenLanguage
import com.example.data.model.VideoQuality
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CreateScreen(
    settings: AppSettings,
    selfTestReport: SelfTestReport,
    pipeline: PipelineProgressUi,
    unfinishedRun: ClipRunEntity?,
    sharedUrl: String?,
    channelVideos: List<ChannelVideoItem>,
    channelLoading: Boolean,
    channelError: String?,
    cookiesImported: Boolean,
    onConsumeSharedUrl: () -> Unit,
    onFetchChannelVideos: (String) -> Unit,
    onClearChannelVideos: () -> Unit,
    onImportCookies: (Uri, (String) -> Unit) -> Unit,
    onIsMeteredNetwork: () -> Boolean,
    onStartRun: (sourceInput: String, isLocalUri: Boolean, quality: VideoQuality, language: SpokenLanguage, customSrtUri: String?) -> Unit,
    onResumeRun: (ClipRunEntity) -> Unit,
    onStopRun: () -> Unit,
    onClearPipelineCard: () -> Unit,
    onSaveApiKey: (AiProvider, String) -> Unit,
    onOpenYouTubeSignIn: () -> Unit,
    onOpenSelfTest: () -> Unit,
    onOpenSettings: () -> Unit,
    parsedPromptReply: String,
    rankingInProgress: Boolean,
    rankingStatus: String?,
    isRendering: Boolean = false,
    renderMessage: String? = null,
    sampleDownloading: Boolean,
    onDownloadTestVideo: ((Uri) -> Unit, (String) -> Unit) -> Unit,
    onParsePrompt: (String) -> Unit,
    onSavePrompt: (String) -> Unit,
    onRankTranscript: (String, String?) -> Unit,
    onOpenClipsTab: () -> Unit,
    onGenerateShorts: (
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage,
        promptText: String,
        explicitKind: String?,
        aspectRatio: String,
        defaultClipCount: Int?,
        defaultEditOptions: ClipEditOptions,
        customSrtUri: String?
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> }
) {
    var urlInput by remember { mutableStateOf("") }
    var selectedLocalUri by remember { mutableStateOf<Uri?>(null) }
    var selectedLocalName by remember { mutableStateOf<String?>(null) }
    var quality by remember { mutableStateOf(VideoQuality.P1080) }
    var language by remember { mutableStateOf(SpokenLanguage.EN) }
    var langMenuExpanded by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var showMeteredDialog by remember { mutableStateOf(false) }
    var cookiesStatusMsg by remember { mutableStateOf<String?>(null) }
    var sampleStatusMsg by remember { mutableStateOf<String?>(null) }
    var replacementKey by remember { mutableStateOf("") }
    var promptText by remember { mutableStateOf("") }
    var selectedKind by remember { mutableStateOf<String?>(null) }
    var selectedAspectRatio by remember { mutableStateOf("9:16") }
    var selectedClipCount by remember { mutableStateOf<Int?>(5) }
    var captionPreset by remember { mutableStateOf("bold") }
    var captionFont by remember { mutableStateOf("") }
    var spokenWordColor by remember { mutableStateOf("") }
    var otherWordsColor by remember { mutableStateOf("") }
    var captionPlacementLabel by remember { mutableStateOf("Bottom") }
    var captionSize by remember { mutableStateOf("m") }
    var selectedLayoutMode by remember { mutableStateOf("auto") }
    var autoEmojisEnabled by remember { mutableStateOf(true) }
    var selectedSrtUri by remember { mutableStateOf<Uri?>(null) }
    var selectedSrtName by remember { mutableStateOf<String?>(null) }
    val localCtx = androidx.compose.ui.platform.LocalContext.current

    LaunchedEffect(sharedUrl) {
        if (!sharedUrl.isNullOrBlank()) {
            urlInput = sharedUrl
            selectedLocalUri = null
            selectedLocalName = null
            onConsumeSharedUrl()
        }
    }

    LaunchedEffect(selectedLocalUri) {
        selectedLocalName = selectedLocalUri?.let { uri ->
            com.example.core.media.SrtParser.getDisplayName(localCtx, uri)
                .ifBlank { uri.lastPathSegment ?: uri.toString() }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedLocalUri = uri
            selectedLocalName = com.example.core.media.SrtParser.getDisplayName(localCtx, uri)
                .ifBlank { uri.lastPathSegment ?: uri.toString() }
            urlInput = ""
            onClearChannelVideos()
        }
    }

    val srtPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedSrtUri = uri
            selectedSrtName = com.example.core.media.SrtParser.getDisplayName(localCtx, uri)
        }
    }

    val cookiesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportCookies(uri) { msg -> cookiesStatusMsg = msg }
        }
    }

    val isChannelInput = remember(urlInput) { SourceDownloader.isChannelUrl(urlInput) }
    val canStart = (selectedLocalUri != null || (SourceDownloader.looksLikeUrl(urlInput) && !isChannelInput)) && !pipeline.isActive && !isRendering

    if (showMeteredDialog) {
        AlertDialog(
            onDismissRequest = { showMeteredDialog = false },
            title = { Text("Mobile data warning") },
            text = { Text("You are on a metered connection. Downloading a long video may use significant mobile data. Continue?") },
            confirmButton = {
                Button(onClick = {
                    showMeteredDialog = false
                    onStartRun(urlInput.trim(), false, quality, language, selectedSrtUri?.toString())
                }) { Text("Download anyway") }
            },
            dismissButton = {
                TextButton(onClick = { showMeteredDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = "ClipMint",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "AI Shorts Studio",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            OutlinedButton(
                onClick = onOpenSelfTest,
                modifier = Modifier.testTag("create_self_test_chip")
            ) {
                Icon(
                    imageVector = Icons.Filled.Memory,
                    contentDescription = "Engine self-test",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (selfTestReport.ffmpegFound) "FFmpeg OK" else "Self-test",
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        // Unfinished Run Resume Banner
        if (unfinishedRun != null && !pipeline.isActive && pipeline.stage != "done") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                shape = RoundedCornerShape(16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "A run didn't finish",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Text(
                            text = "${unfinishedRun.title} (${unfinishedRun.status})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { onResumeRun(unfinishedRun) },
                        modifier = Modifier.testTag("resume_unfinished_run_button")
                    ) {
                        Text("Resume")
                    }
                }
            }
        }

        // Active / Completed Pipeline Progress Card
        if (pipeline.stage != "idle") {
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
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            when (pipeline.stage) {
                                "done" -> Icon(Icons.Filled.CheckCircle, null, tint = StatusOk)
                                "failed" -> Icon(Icons.Filled.Error, null, tint = StatusErr)
                                "stopped", "paused" -> Icon(Icons.Filled.Warning, null, tint = StatusWarn)
                                else -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            }
                            Text(
                                text = pipeline.title.ifBlank { pipeline.stage },
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = "${pipeline.percent}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    LinearProgressIndicator(
                        progress = { (pipeline.percent / 100f).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )

                    Text(
                        text = buildString {
                            append(pipeline.message)
                            if (pipeline.speedLabel.isNotBlank()) append(" • ${pipeline.speedLabel}")
                            if (pipeline.elapsedSeconds > 0L) append(" • ${pipeline.elapsedSeconds}s")
                            if (pipeline.totalChunks > 0) append(" • ${pipeline.completedChunks}/${pipeline.totalChunks} chunks")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    pipeline.errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusErr
                        )
                    }

                    if (pipeline.needsYouTubeSignIn) {
                        Button(
                            onClick = onOpenYouTubeSignIn,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("error_youtube_signin_button")
                        ) {
                            Icon(Icons.Filled.Cookie, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign in to YouTube (save cookies)")
                        }
                    }

                    // Inline key replacement box on quota/auth errors
                    if (pipeline.needsNewKeyForProvider != null) {
                        val targetProvider = pipeline.needsNewKeyForProvider
                        OutlinedTextField(
                            value = replacementKey,
                            onValueChange = { replacementKey = it },
                            label = { Text("Paste new ${targetProvider.displayName} key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            trailingIcon = {
                                TextButton(onClick = {
                                    val detected = AiProvider.detectFromKeyPrefix(replacementKey) ?: targetProvider
                                    onSaveApiKey(detected, replacementKey)
                                    replacementKey = ""
                                }) {
                                    Text("Save")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Controls
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (pipeline.isActive) {
                            OutlinedButton(
                                onClick = onStopRun,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("pipeline_stop_button"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusErr)
                            ) {
                                Icon(Icons.Filled.Stop, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop")
                            }
                        } else {
                            if (pipeline.stage == "failed" || pipeline.stage == "stopped") {
                                if (unfinishedRun != null) {
                                    Button(
                                        onClick = { onResumeRun(unfinishedRun) },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text("Try again / Resume")
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = onClearPipelineCard,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Dismiss")
                            }
                        }
                    }

                    // Transcript preview when complete
                    if (pipeline.stage == "done" && pipeline.transcriptPreview.isNotBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Subtitles, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Transcript ready • ${pipeline.transcriptWordCount} words • ${pipeline.transcriptLanguage}" +
                                    if (pipeline.liveChatPath != null) " • Live chat saved" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = pipeline.transcriptPreview + if (pipeline.transcriptPreview.length >= 600) "…" else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = { onRankTranscript(promptText, selectedKind) },
                            enabled = !rankingInProgress,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("create_rank_highlights_button")
                        ) {
                            if (rankingInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (rankingInProgress) "Ranking highlights..." else "Rank highlights (Phase 3)")
                        }
                        rankingStatus?.let { status ->
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.clickable {
                                    if (status.contains("Your Clips")) onOpenClipsTab()
                                }
                            )
                        }
                    }

                    // Expandable live log
                    if (pipeline.logs.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showLogs = !showLogs }
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Pipeline log (${pipeline.logs.size})", style = MaterialTheme.typography.labelMedium)
                            Icon(
                                if (showLogs) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle log"
                            )
                        }
                        AnimatedVisibility(visible = showLogs) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = pipeline.logs.takeLast(25).joinToString("\n"),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Source Selection Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("1. Source video", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = {
                        urlInput = it
                        if (it.isNotBlank()) {
                            selectedLocalUri = null
                            selectedLocalName = null
                        }
                    },
                    label = { Text("YouTube video or channel link") },
                    placeholder = { Text("https://youtube.com/watch?v=... or /@channel") },
                    leadingIcon = { Icon(Icons.Filled.Link, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_url_input")
                )

                if (isChannelInput) {
                    Button(
                        onClick = { onFetchChannelVideos(urlInput) },
                        enabled = !channelLoading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (channelLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (channelLoading) "Loading channel..." else "Load recent videos")
                    }
                }

                channelError?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = StatusErr)
                }

                if (channelVideos.isNotEmpty()) {
                    Text("Pick a video from channel:", style = MaterialTheme.typography.labelMedium)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        channelVideos.take(10).forEach { vid ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable {
                                        urlInput = vid.url
                                        onClearChannelVideos()
                                    }
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, tint = MaterialTheme.colorScheme.primary)
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = vid.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    vid.durationSeconds?.let { sec ->
                                        Text(
                                            text = "${sec / 60}:${String.format("%02d", sec % 60)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { videoPicker.launch(arrayOf("video/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("create_pick_local_video_button")
                    ) {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedLocalUri != null) "Change file" else "Local video")
                    }
                    OutlinedButton(
                        onClick = { cookiesPicker.launch(arrayOf("text/plain", "*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("create_import_cookies_button")
                    ) {
                        Icon(Icons.Filled.Cookie, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (cookiesImported) "Cookies ✓" else "cookies.txt")
                    }
                }

                selectedLocalUri?.let { uri ->
                    val displayName = selectedLocalName
                        ?.takeIf { it.isNotBlank() }
                        ?: uri.lastPathSegment
                        ?: uri.toString()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Selected video:",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onOpenYouTubeSignIn,
                    modifier = Modifier.testTag("create_youtube_signin_button")
                ) {
                    Text(if (cookiesImported) "Update YouTube sign-in cookies" else "Or sign in to YouTube in-app")
                }
                OutlinedButton(
                    onClick = {
                        onDownloadTestVideo(
                            { uri ->
                                selectedLocalUri = uri
                                urlInput = ""
                                onClearChannelVideos()
                            },
                            { msg -> sampleStatusMsg = msg }
                        )
                    },
                    enabled = !sampleDownloading,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("create_download_test_video_button")
                ) {
                    if (sampleDownloading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (sampleDownloading) "Downloading test video..." else "Download sample test video to phone")
                }
                sampleStatusMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
                cookiesStatusMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        // Quality & Spoken Language Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("2. Download & transcription", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                Text("Quality", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoQuality.entries.forEach { q ->
                        FilterChip(
                            selected = quality == q,
                            onClick = { quality = q },
                            label = { Text(q.label) },
                            modifier = Modifier.testTag("create_quality_${q.id}")
                        )
                    }
                }

                ExposedDropdownMenuBox(
                    expanded = langMenuExpanded,
                    onExpandedChange = { langMenuExpanded = it }
                ) {
                    OutlinedTextField(
                        value = "${language.label} (${language.code})",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Spoken language") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = langMenuExpanded) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )
                    ExposedDropdownMenu(
                        expanded = langMenuExpanded,
                        onDismissRequest = { langMenuExpanded = false }
                    ) {
                        SpokenLanguage.entries.forEach { lang ->
                            DropdownMenuItem(
                                text = { Text("${lang.label} (${lang.code})") },
                                onClick = {
                                    language = lang
                                    langMenuExpanded = false
                                }
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Subtitle file (Optional — skip Whisper)", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { srtPicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*")) },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("create_pick_srt_button")
                    ) {
                        Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (selectedSrtName != null) "Change .SRT / .VTT" else "Upload .SRT / .VTT",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (selectedSrtUri != null) {
                        TextButton(
                            onClick = {
                                selectedSrtUri = null
                                selectedSrtName = null
                            },
                            modifier = Modifier.testTag("create_clear_srt_button")
                        ) {
                            Text("Remove")
                        }
                    }
                }
                if (selectedSrtName != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(StatusOk.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = StatusOk,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Selected .SRT / .VTT (Whisper skipped):",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusOk,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = selectedSrtName!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Filled.CloudUpload,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "No .SRT attached: cloud transcription (${settings.transcriptionEngine.label}) will upload audio chunks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Phase 3: What to make prompt box
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("3. What to make (Phase 3)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text("Describe clips or exact range (e.g. '5 funny clips' or 'cut 0:05 to 0:25')") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_prompt_input")
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        null to "Auto kind",
                        "stream" to "Stream",
                        "podcast" to "Podcast",
                        "vlog" to "Vlog",
                        "tutorial" to "Tutorial",
                        "sports" to "Sports"
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = selectedKind == id,
                            onClick = {
                                selectedKind = id
                                if (id == "stream") {
                                    selectedLayoutMode = "stacked"
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag(
                                if (id == null) "create_kind_auto" else "create_kind_$id"
                            )
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = { onParsePrompt(promptText) },
                        modifier = Modifier.weight(1f).testTag("create_parse_prompt_button")
                    ) {
                        Text("Preview plan")
                    }
                    OutlinedButton(
                        onClick = { onSavePrompt(promptText) },
                        enabled = promptText.isNotBlank(),
                        modifier = Modifier.weight(1f).testTag("create_save_prompt_button")
                    ) {
                        Text("Save prompt")
                    }
                }
                if (parsedPromptReply.isNotBlank()) {
                    Text(
                        text = parsedPromptReply,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Shape / Aspect ratio", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("9:16", "16:9", "1:1", "4:5").forEach { ar ->
                        FilterChip(
                            selected = selectedAspectRatio == ar,
                            onClick = { selectedAspectRatio = ar },
                            label = { Text(ar) },
                            modifier = Modifier.testTag("create_ratio_${ar.replace(':', '_')}")
                        )
                    }
                }

                Text("Default clips", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val clipCountChoices: List<Pair<Int?, String>> = listOf(
                        null to "Custom",
                        5 to "5",
                        10 to "10",
                        15 to "15",
                        20 to "20",
                        50 to "50"
                    )
                    clipCountChoices.forEach { (count, label) ->
                        FilterChip(
                            selected = selectedClipCount == count,
                            onClick = { selectedClipCount = count },
                            label = { Text(label) },
                            modifier = Modifier.testTag(
                                if (count == null) "create_clips_count_custom"
                                else "create_clips_count_$count"
                            )
                        )
                    }
                }
                if (selectedClipCount == null) {
                    val promptCount = remember(promptText) {
                        com.example.core.ranking.PromptParser.parseLocal(promptText).numClips
                    }
                    Text(
                        text = if (promptCount != null) {
                            "Custom: prompt asks for $promptCount clip(s)."
                        } else {
                            "Custom: follows your prompt (or picks automatically if no number is written)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // 4. Edit Card (applied to every clip after it is cut)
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
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Edit", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Applied to every clip",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    "Captions. Burned in, the spoken word lit up",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(
                        listOf(
                            "off" to "Off",
                            "bold" to "BOLD",
                            "punch" to "PUNCH",
                            "clean" to "Clean",
                            "comic" to "COMIC"
                        )
                    ) { (id, label) ->
                        FilterChip(
                            selected = captionPreset == id,
                            onClick = { captionPreset = id },
                            label = { Text(label, fontWeight = if (id == "bold" || id == "punch") FontWeight.Black else FontWeight.Medium) },
                            modifier = Modifier.testTag("create_caption_preset_$id")
                        )
                    }
                }

                Text("Font", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        FilterChip(
                            selected = captionFont.isBlank(),
                            onClick = { captionFont = "" },
                            label = { Text("Style's own") }
                        )
                    }
                    items(MediaLibraryManager.BUILT_IN_FONTS) { font ->
                        FilterChip(
                            selected = captionFont == font,
                            onClick = { captionFont = font },
                            label = { Text(font) }
                        )
                    }
                }

                // Spoken word color dots
                Text("Spoken word", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilterChip(
                            selected = spokenWordColor.isBlank(),
                            onClick = { spokenWordColor = "" },
                            label = { Text("Style") }
                        )
                    }
                    items(MediaLibraryManager.SPOKEN_WORD_COLORS) { (hex, _) ->
                        CreateColorDot(
                            hex = hex,
                            selected = spokenWordColor.equals(hex, ignoreCase = true),
                            onClick = { spokenWordColor = hex }
                        )
                    }
                }

                // Other words color dots
                Text("Other words", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item {
                        FilterChip(
                            selected = otherWordsColor.isBlank(),
                            onClick = { otherWordsColor = "" },
                            label = { Text("Style") }
                        )
                    }
                    items(MediaLibraryManager.OTHER_WORD_COLORS) { (hex, _) ->
                        CreateColorDot(
                            hex = hex,
                            selected = otherWordsColor.equals(hex, ignoreCase = true),
                            onClick = { otherWordsColor = hex }
                        )
                    }
                }

                // Placement: Auto / Top / Middle / Bottom
                Text("Placement", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Auto", "Top", "Middle", "Bottom")) { label ->
                        FilterChip(
                            selected = captionPlacementLabel == label,
                            onClick = { captionPlacementLabel = label },
                            label = { Text(label) },
                            modifier = Modifier.testTag("create_placement_${label.lowercase()}")
                        )
                    }
                }

                // Size: Small / Medium / Large / Huge
                Text("Size", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("s" to "Small", "m" to "Medium", "l" to "Large", "xl" to "Huge")) { (id, label) ->
                        FilterChip(
                            selected = captionSize == id,
                            onClick = { captionSize = id },
                            label = { Text(label) },
                            modifier = Modifier.testTag("create_size_$id")
                        )
                    }
                }

                // Auto emojis checkbox
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { autoEmojisEnabled = !autoEmojisEnabled }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = autoEmojisEnabled,
                        onCheckedChange = { autoEmojisEnabled = it },
                        modifier = Modifier.testTag("create_auto_emojis_checkbox")
                    )
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Auto emojis in captions",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "Adds matching emojis next to key spoken words",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Screen layout / Split screen auto-detection
                Text("Screen layout (9:16)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "auto" to "Auto",
                        "stacked" to "Split screen",
                        "facetrack" to "Face track",
                        "center" to "Center"
                    ).forEach { (id, label) ->
                        FilterChip(
                            selected = selectedLayoutMode == id,
                            onClick = { selectedLayoutMode = id },
                            label = { Text(label) },
                            modifier = Modifier.testTag("create_layout_$id")
                        )
                    }
                }
                Text(
                    text = when (selectedLayoutMode) {
                        "stacked" -> "Checks for a creator face on the PC screen. If detected, face stays on top and only the remaining game/PC screen (excluding the cam) stays on bottom in 9:16; otherwise falls back to center."
                        "auto" -> "Automatically uses split screen (face top, remaining screen excluding cam on bottom) when a creator/webcam face is detected."
                        "facetrack" -> "Keeps the detected speaker face centered inside the frame."
                        else -> "Center-crops the video cleanly to the chosen aspect ratio."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        val currentPlacementValue = when (captionPlacementLabel) {
            "Top" -> ClipEditOptions.PLACEMENT_TOP
            "Middle" -> ClipEditOptions.PLACEMENT_MIDDLE
            "Auto" -> ClipEditOptions.PLACEMENT_AUTO
            else -> ClipEditOptions.PLACEMENT_BOTTOM
        }
        val currentDefaultLook = ClipEditOptions(
            captionPreset = captionPreset,
            captionFont = captionFont,
            spokenWordColor = spokenWordColor,
            otherWordsColor = otherWordsColor,
            captionPlacement = currentPlacementValue,
            captionSize = captionSize,
            aspectRatio = selectedAspectRatio,
            layoutMode = selectedLayoutMode,
            cutPauses = true,
            punchIns = true,
            showEmojis = autoEmojisEnabled,
            addSfx = true,
            useCustomSfxAuto = true,
            musicLevel = "medium"
        )

        // One-Click Generate Shorts Button (fetch -> transcribe -> rank -> auto-edit & render)
        Button(
            onClick = {
                val local = selectedLocalUri
                if (local != null) {
                    onGenerateShorts(
                        local.toString(),
                        true,
                        quality,
                        language,
                        promptText,
                        selectedKind,
                        selectedAspectRatio,
                        selectedClipCount,
                        currentDefaultLook,
                        selectedSrtUri?.toString()
                    )
                } else if (onIsMeteredNetwork()) {
                    showMeteredDialog = true
                } else {
                    onGenerateShorts(
                        urlInput.trim(),
                        false,
                        quality,
                        language,
                        promptText,
                        selectedKind,
                        selectedAspectRatio,
                        selectedClipCount,
                        currentDefaultLook,
                        selectedSrtUri?.toString()
                    )
                }
            },
            enabled = canStart && !rankingInProgress && !isRendering,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("create_generate_shorts_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            if (pipeline.isActive || rankingInProgress || isRendering) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
            } else {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
            }
            Spacer(Modifier.width(8.dp))
            val countLabel = if (selectedClipCount != null) {
                "$selectedClipCount"
            } else {
                val pCount = com.example.core.ranking.PromptParser.parseLocal(promptText).numClips
                if (pCount != null) "$pCount from prompt" else "Custom"
            }
            Text(
                text = when {
                    isRendering -> "Rendering Shorts..."
                    pipeline.isActive || rankingInProgress -> "Generating Shorts..."
                    else -> "Generate Shorts ($countLabel • $selectedAspectRatio)"
                },
                style = MaterialTheme.typography.titleSmall
            )
        }

        // Inline Render Section inside Create tab (keeps auto-rendering visible here while Clips tab only plays/downloads)
        if (isRendering || renderMessage != null || rankingStatus != null) {
            val isErrorStatus = (rankingStatus ?: renderMessage ?: "").let {
                it.contains("fail", ignoreCase = true) || it.contains("crash", ignoreCase = true) || it.contains("error", ignoreCase = true)
            }
            val isDoneStatus = !isRendering && !rankingInProgress && !pipeline.isActive &&
                (rankingStatus?.startsWith("Done", ignoreCase = true) == true ||
                    renderMessage?.startsWith("Done", ignoreCase = true) == true)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("create_render_status_card"),
                colors = CardDefaults.cardColors(
                    containerColor = when {
                        isDoneStatus -> StatusOk.copy(alpha = 0.12f)
                        isErrorStatus && !isRendering -> StatusErr.copy(alpha = 0.10f)
                        else -> MaterialTheme.colorScheme.surfaceVariant
                    }
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when {
                            isRendering || rankingInProgress -> CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp
                            )
                            isDoneStatus -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusOk)
                            isErrorStatus -> Icon(Icons.Filled.Error, contentDescription = null, tint = StatusErr)
                            else -> Icon(Icons.Filled.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                        Text(
                            text = when {
                                isRendering -> "Auto-render in progress"
                                rankingInProgress -> "Ranking highlights..."
                                isDoneStatus -> "Render complete"
                                isErrorStatus -> "Render issue"
                                else -> "Pipeline status"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (isRendering) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                    rankingStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    renderMessage?.takeIf { it.isNotBlank() && it != rankingStatus }?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isRendering) {
                            OutlinedButton(
                                onClick = onStopRun,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("create_render_stop_button"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusErr)
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop render")
                            }
                        }
                        if (isDoneStatus || (rankingStatus?.contains("Your Clips", ignoreCase = true) == true)) {
                            Button(
                                onClick = onOpenClipsTab,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("create_open_clips_button")
                            ) {
                                Text("Open Your Clips")
                            }
                        }
                    }
                }
            }
        }

        // Secondary step-by-step button
        OutlinedButton(
            onClick = {
                val local = selectedLocalUri
                if (local != null) {
                    onStartRun(local.toString(), true, quality, language, selectedSrtUri?.toString())
                } else if (onIsMeteredNetwork()) {
                    showMeteredDialog = true
                } else {
                    onStartRun(urlInput.trim(), false, quality, language, selectedSrtUri?.toString())
                }
            },
            enabled = canStart,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("create_start_phase2_button"),
            shape = RoundedCornerShape(14.dp)
        ) {
            Text(
                text = when {
                    pipeline.isActive -> "Processing..."
                    selectedSrtUri != null -> "Import video & .SRT only"
                    else -> "Fetch & Transcribe only"
                },
                style = MaterialTheme.typography.labelLarge
            )
        }

        if (selectedSrtUri == null && !settings.hasKeyFor(AiProvider.GROQ) && !settings.hasKeyFor(AiProvider.GEMINI)) {
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text("Add a Groq or Gemini key in Settings (or upload an .SRT file)")
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun CreateColorDot(
    hex: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val swatch = remember(hex) {
        try {
            Color(android.graphics.Color.parseColor("#$hex"))
        } catch (_: Exception) {
            Color.White
        }
    }
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .padding(3.dp)
            .clip(CircleShape)
            .background(swatch)
            .clickable(onClick = onClick)
    )
}
