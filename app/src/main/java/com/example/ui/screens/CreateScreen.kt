package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.activity.result.PickVisualMediaRequest
import android.widget.Toast
import java.io.File
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.media.SourceDownloader
import com.example.core.media.SrtParser
import com.example.core.ranking.PromptParser
import com.example.core.render.MediaLibraryManager
import com.example.data.local.ClipRunEntity
import com.example.data.local.CreateEditDefaults
import com.example.data.local.EditDefaultsStore
import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import com.example.data.model.ChannelVideoItem
import com.example.data.model.ClipEditOptions
import com.example.data.model.PipelineProgressUi
import com.example.data.model.SelfTestReport
import com.example.data.model.SpokenLanguage
import com.example.data.model.VideoQuality
import com.example.ui.theme.AccentRed
import com.example.ui.theme.ClipMintBrandHeader
import com.example.ui.theme.ClipMintCardShape
import com.example.ui.theme.ClipMintInputShape
import com.example.ui.theme.ClipMintPillChip
import com.example.ui.theme.NumberedSectionHeader
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn
import com.example.ui.theme.clipMintCardBorder
import com.example.ui.theme.clipMintCardColors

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
    ) -> Unit = { _, _, _, _, _, _, _, _, _, _ -> },
    onBurnCaptionsOnly: (
        sourceInput: String,
        isLocalUri: Boolean,
        quality: VideoQuality,
        language: SpokenLanguage,
        aspectRatio: String,
        defaultEditOptions: ClipEditOptions,
        customSrtUri: String?
    ) -> Unit = { _, _, _, _, _, _, _ -> }
) {
    var urlInput by rememberSaveable { mutableStateOf("") }
    var selectedLocalUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedLocalName by rememberSaveable { mutableStateOf<String?>(null) }
    var quality by rememberSaveable { mutableStateOf(VideoQuality.P1080) }
    var language by rememberSaveable { mutableStateOf(SpokenLanguage.EN) }
    var langMenuExpanded by remember { mutableStateOf(false) }
    var showLogs by rememberSaveable { mutableStateOf(false) }
    var showMeteredDialog by rememberSaveable { mutableStateOf(false) }
    var pendingMeteredAction by rememberSaveable { mutableStateOf("generate") }
    var cookiesStatusMsg by rememberSaveable { mutableStateOf<String?>(null) }
    var replacementKey by rememberSaveable { mutableStateOf("") }
    var promptText by rememberSaveable { mutableStateOf("") }
    var captionsOnly by rememberSaveable { mutableStateOf(false) }
    var selectedKind by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedAspectRatio by rememberSaveable { mutableStateOf("auto") }
    var selectedClipCount by rememberSaveable { mutableStateOf<Int?>(null) }
    var useOtherClipCount by rememberSaveable { mutableStateOf(false) }
    var otherClipCountText by rememberSaveable { mutableStateOf("12") }
    val localCtx = LocalContext.current
    val initialEdit = remember { EditDefaultsStore.load(localCtx) }
    var editDefaults by remember { mutableStateOf(initialEdit) }
    var musicTrackCount by remember { mutableIntStateOf(MediaLibraryManager.listMusicTracks(localCtx).size) }
    var savedLogoPath by remember {
        mutableStateOf(
            initialEdit.logoPath?.takeIf { File(it).exists() }
                ?: MediaLibraryManager.listLogos(localCtx).firstOrNull()?.absolutePath
        )
    }
    var selectedSrtUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var selectedSrtName by rememberSaveable { mutableStateOf<String?>(null) }

    val promptParsed = remember(promptText) {
        PromptParser.parseLocal(promptText)
    }
    val chipOrOtherCount = if (useOtherClipCount) {
        otherClipCountText.toIntOrNull()?.coerceIn(1, 100)
    } else {
        selectedClipCount
    }
    val promptCountWins = promptParsed.numClips != null
    val effectiveClipCount = promptParsed.numClips ?: chipOrOtherCount
    val effectiveAspectRatio = if (selectedAspectRatio == "auto") {
        promptParsed.aspectRatio ?: "9:16"
    } else {
        selectedAspectRatio
    }
    val effectiveKind = selectedKind ?: promptParsed.contentKind
    val resolvedLogoPath = savedLogoPath?.takeIf { File(it).exists() }

    val updateEdit: (CreateEditDefaults) -> Unit = { next ->
        editDefaults = next
        EditDefaultsStore.save(localCtx, next)
    }

    val hasStockKeys = settings.pexelsKey.isNotBlank() || settings.pixabayKey.isNotBlank()
    val isStreamSelected = effectiveKind == "stream"

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            val saved = MediaLibraryManager.importLogoToLibrary(localCtx, uri)
            if (saved != null) {
                savedLogoPath = saved.absolutePath
                updateEdit(editDefaults.copy(logoPath = saved.absolutePath, showLogo = true))
                Toast.makeText(localCtx, "Logo saved.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val musicFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            val imported = MediaLibraryManager.importMusicFolder(localCtx, treeUri)
            musicTrackCount = MediaLibraryManager.listMusicTracks(localCtx).size
            if (imported > 0) {
                updateEdit(editDefaults.copy(musicEnabled = true))
                Toast.makeText(localCtx, "Imported $imported track(s).", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(localCtx, "No audio files found in that folder.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val captionPreset = editDefaults.captionPreset
    val captionFont = editDefaults.captionFont
    val spokenWordColor = editDefaults.spokenWordColor
    val otherWordsColor = editDefaults.otherWordsColor
    val captionPlacementLabel = editDefaults.captionPlacementLabel
    val captionSize = editDefaults.captionSize
    val selectedLayoutMode = editDefaults.layoutMode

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
            SrtParser.getDisplayName(localCtx, uri)
                .ifBlank { uri.lastPathSegment ?: uri.toString() }
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            selectedLocalUri = uri
            selectedLocalName = SrtParser.getDisplayName(localCtx, uri)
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
            selectedSrtName = SrtParser.getDisplayName(localCtx, uri)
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top bar: Red play logo + "ClipMint" + compact engine status pill
        ClipMintBrandHeader(
            modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
            trailing = {
                Surface(
                    onClick = onOpenSelfTest,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("create_self_test_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Memory,
                            contentDescription = "Engine self-test",
                            tint = if (selfTestReport.ffmpegFound) StatusOk else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = if (selfTestReport.ffmpegFound) "FFmpeg OK" else "Self-test",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        )

        // Unfinished Run Resume Banner
        if (unfinishedRun != null && !pipeline.isActive && pipeline.stage != "done") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                border = clipMintCardBorder(),
                shape = ClipMintCardShape
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Filled.Warning, contentDescription = null, tint = StatusWarn)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "A run didn't finish",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${unfinishedRun.title} (${unfinishedRun.status})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Button(
                        onClick = { onResumeRun(unfinishedRun) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("resume_unfinished_run_button")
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
                colors = clipMintCardColors(),
                border = clipMintCardBorder(),
                shape = ClipMintCardShape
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
                                else -> CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentRed
                                )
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
                            color = if (pipeline.stage == "done") StatusOk else AccentRed
                        )
                    }

                    LinearProgressIndicator(
                        progress = { (pipeline.percent / 100f).coerceIn(0f, 1f) },
                        color = if (pipeline.stage == "done") StatusOk else AccentRed,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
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
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("error_youtube_signin_button")
                        ) {
                            Icon(Icons.Filled.Cookie, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Sign in to YouTube (save cookies)")
                        }
                    }

                    if (pipeline.needsNewKeyForProvider != null) {
                        val targetProvider = pipeline.needsNewKeyForProvider
                        OutlinedTextField(
                            value = replacementKey,
                            onValueChange = { replacementKey = it },
                            label = { Text("Paste new ${targetProvider.displayName} key") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                            shape = ClipMintInputShape,
                            trailingIcon = {
                                TextButton(onClick = {
                                    val detected = AiProvider.detectFromKeyPrefix(replacementKey) ?: targetProvider
                                    onSaveApiKey(detected, replacementKey)
                                    replacementKey = ""
                                }) {
                                    Text("Save", color = MaterialTheme.colorScheme.tertiary)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (pipeline.isActive) {
                            OutlinedButton(
                                onClick = onStopRun,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("pipeline_stop_button"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusErr),
                                border = BorderStroke(1.dp, StatusErr.copy(alpha = 0.6f))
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
                                        shape = CircleShape,
                                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                                        modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                                    ) {
                                        Text("Try again / Resume")
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = onClearPipelineCard,
                                shape = CircleShape,
                                border = clipMintCardBorder(),
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Text("Dismiss")
                            }
                        }
                    }

                    // Transcript preview when complete
                    if (pipeline.stage == "done" && pipeline.transcriptPreview.isNotBlank()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(Icons.Filled.Subtitles, null, tint = StatusOk, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Transcript ready • ${pipeline.transcriptWordCount} words • ${pipeline.transcriptLanguage}" +
                                    if (pipeline.liveChatPath != null) " • Live chat saved" else "",
                                style = MaterialTheme.typography.labelMedium,
                                color = StatusOk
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
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("create_rank_highlights_button")
                        ) {
                            if (rankingInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            Text(if (rankingInProgress) "Ranking highlights..." else "Rank highlights")
                        }
                        rankingStatus?.let { status ->
                            Text(
                                text = status,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.clickable {
                                    if (status.contains("Your Clips", ignoreCase = true) ||
                                        status.contains("Your clips", ignoreCase = true)
                                    ) onOpenClipsTab()
                                }
                            )
                        }
                    }

                    if (pipeline.logs.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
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

        // 1. SOURCE CARD
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = clipMintCardColors(),
            border = clipMintCardBorder(),
            shape = ClipMintCardShape
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NumberedSectionHeader(number = 1, title = "Source")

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
                    shape = ClipMintInputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_url_input")
                )

                if (isChannelInput) {
                    Button(
                        onClick = { onFetchChannelVideos(urlInput) },
                        enabled = !channelLoading,
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    ) {
                        if (channelLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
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
                                Icon(Icons.Filled.PlayArrow, null, tint = AccentRed)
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

                // Local video button
                OutlinedButton(
                    onClick = { videoPicker.launch(arrayOf("video/*")) },
                    shape = RoundedCornerShape(12.dp),
                    border = clipMintCardBorder(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("create_pick_local_video_button")
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (selectedLocalUri != null) "Change local video" else "Local video")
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
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp))
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = StatusOk,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Selected video:",
                                style = MaterialTheme.typography.labelSmall,
                                color = StatusOk,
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

                // .SRT / .VTT upload (same behaviour: skips Whisper when attached)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = { srtPicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        border = clipMintCardBorder(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("create_pick_srt_button")
                    ) {
                        Icon(Icons.Filled.Subtitles, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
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
                            Text("Remove", color = StatusErr)
                        }
                    }
                }
                if (selectedSrtName != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(StatusOk.copy(alpha = 0.12f))
                            .border(1.dp, StatusOk.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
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
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "Optional .SRT/.VTT skips Whisper. Otherwise ${settings.transcriptionEngine.label} transcribes audio chunks.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                // Cookies & Sign-in below
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { cookiesPicker.launch(arrayOf("text/plain", "*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        border = clipMintCardBorder(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("create_import_cookies_button")
                    ) {
                        Icon(
                            Icons.Filled.Cookie,
                            contentDescription = null,
                            tint = if (cookiesImported) StatusOk else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (cookiesImported) "Cookies ✓" else "cookies.txt")
                    }
                    TextButton(
                        onClick = onOpenYouTubeSignIn,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("create_youtube_signin_button")
                    ) {
                        Text(
                            text = if (cookiesImported) "Update sign-in" else "Sign in to YouTube",
                            color = MaterialTheme.colorScheme.tertiary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                cookiesStatusMsg?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = StatusOk)
                }
            }
        }

        // 2. WHAT TO MAKE CARD
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = clipMintCardColors(),
            border = clipMintCardBorder(),
            shape = ClipMintCardShape
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NumberedSectionHeader(number = 2, title = "What to make")

                CreateEditToggleRow(
                    title = "Captions only (whole video)",
                    subtitle = "Burn captions on the entire video — no ranking and no cutting",
                    checked = captionsOnly,
                    testTag = "create_toggle_captions_only",
                    onCheckedChange = { captionsOnly = it }
                )

                // Example prompt chips wrap cleanly on all widths
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "5 funny clips",
                        "10 stream highlights",
                        "Cut 1:00 to 1:45",
                        "Podcast best takes, 20-35s",
                        "3 epic tutorial moments"
                    ).forEach { example ->
                        ClipMintPillChip(
                            selected = promptText.trim().equals(example, ignoreCase = true),
                            onClick = { promptText = example },
                            label = { Text(example) },
                            modifier = Modifier.testTag(
                                "create_example_chip_${example.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')}"
                            )
                        )
                    }
                }

                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text("Describe clips or exact range (e.g. '5 funny clips' or 'cut 0:05 to 0:25')") },
                    minLines = 4,
                    maxLines = 6,
                    shape = ClipMintInputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("create_prompt_input")
                )

                // Live local reply (zero API calls)
                val liveReplyText = remember(promptText, promptParsed, effectiveClipCount, chipOrOtherCount, promptCountWins, selectedAspectRatio, effectiveAspectRatio, effectiveKind) {
                    if (promptParsed.exactRange != null) {
                        promptParsed.reply
                    } else {
                        buildString {
                            when {
                                promptCountWins -> {
                                    append("${promptParsed.numClips} clips (number from prompt")
                                    if (chipOrOtherCount != null && chipOrOtherCount != promptParsed.numClips) {
                                        append(", overrides $chipOrOtherCount")
                                    }
                                    append(")")
                                }
                                effectiveClipCount != null -> append("$effectiveClipCount clips")
                                else -> append("Auto (about 1 clip per 4 minutes)")
                            }
                            if (effectiveKind != null) append(" ($effectiveKind)")
                            val minS = promptParsed.minClipSeconds
                            val maxS = promptParsed.maxClipSeconds
                            if (minS != null && maxS != null) {
                                append(", ${minS}-${maxS}s each")
                            }
                            append(", $effectiveAspectRatio")
                            if (selectedAspectRatio == "auto" && promptParsed.aspectRatio != null) {
                                append(" from words")
                            }
                            append(".")
                        }
                    }
                }
                Text(
                    text = liveReplyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.testTag("create_local_prompt_reply")
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { onParsePrompt(promptText) },
                        shape = CircleShape,
                        border = clipMintCardBorder(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("create_parse_prompt_button")
                    ) {
                        Text("Preview plan")
                    }
                    OutlinedButton(
                        onClick = { onSavePrompt(promptText) },
                        enabled = promptText.isNotBlank(),
                        shape = CircleShape,
                        border = clipMintCardBorder(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("create_save_prompt_button")
                    ) {
                        Text("Save prompt")
                    }
                }
                if (parsedPromptReply.isNotBlank() && parsedPromptReply != liveReplyText) {
                    Text(
                        text = parsedPromptReply,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                // Shape / Aspect ratio
                Text("Shape", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "auto" to "From my words",
                        "9:16" to "9:16",
                        "4:5" to "4:5",
                        "1:1" to "1:1",
                        "16:9" to "16:9"
                    ).forEach { (ar, label) ->
                        ClipMintPillChip(
                            selected = selectedAspectRatio == ar,
                            onClick = { selectedAspectRatio = ar },
                            label = { Text(label) },
                            modifier = Modifier.testTag("create_ratio_${ar.replace(':', '_')}")
                        )
                    }
                }

                // Kind
                Text("Kind", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        null to "Work it out",
                        "stream" to "Stream or gaming",
                        "vlog" to "Vlog",
                        "podcast" to "Podcast or interview",
                        "tutorial" to "Tutorial",
                        "sports" to "Sports or fights",
                        "other" to "Something else"
                    ).forEach { (id, label) ->
                        ClipMintPillChip(
                            selected = selectedKind == id,
                            onClick = {
                                selectedKind = id
                                if (id == "stream") {
                                    updateEdit(editDefaults.copy(layoutMode = "stacked"))
                                }
                            },
                            label = { Text(label) },
                            modifier = Modifier.testTag(
                                if (id == null) "create_kind_auto" else "create_kind_$id"
                            )
                        )
                    }
                }

                // Clip count
                if (captionsOnly) {
                    Text(
                        text = "Captions-only mode keeps the whole video intact as 1 output.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("create_captions_only_count_note")
                    )
                } else {
                    Text("Clip count", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                    ClipMintPillChip(
                        selected = !useOtherClipCount && selectedClipCount == null,
                        onClick = {
                            useOtherClipCount = false
                            selectedClipCount = null
                        },
                        label = { Text("Auto (about 1 clip per 4 minutes)") },
                        modifier = Modifier.testTag("create_clips_count_auto")
                    )
                    listOf(5, 10, 20, 50).forEach { count ->
                        ClipMintPillChip(
                            selected = !useOtherClipCount && selectedClipCount == count,
                            onClick = {
                                useOtherClipCount = false
                                selectedClipCount = count
                            },
                            label = { Text(count.toString()) },
                            modifier = Modifier.testTag("create_clips_count_$count")
                        )
                    }
                    ClipMintPillChip(
                        selected = useOtherClipCount,
                        onClick = { useOtherClipCount = true },
                        label = { Text("Other") },
                        modifier = Modifier.testTag("create_clips_count_other")
                    )
                    }
                    if (useOtherClipCount) {
                        OutlinedTextField(
                            value = otherClipCountText,
                            onValueChange = { raw ->
                                val digits = raw.filter { it.isDigit() }.take(3)
                                otherClipCountText = digits
                            },
                            label = { Text("Number of clips (1 to 100)") },
                            singleLine = true,
                            isError = otherClipCountText.toIntOrNull()?.let { it !in 1..100 } ?: true,
                            supportingText = {
                                val parsed = otherClipCountText.toIntOrNull()
                                if (parsed == null || parsed !in 1..100) {
                                    Text("Enter a number from 1 to 100.")
                                }
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            shape = ClipMintInputShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_clips_count_other_input")
                        )
                    }
                    if (promptCountWins) {
                        Text(
                            text = "Your prompt asks for ${promptParsed.numClips} clip(s), which overrides the chip selection.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                }
            }
        }

        // EDIT CARD (directly under What to make)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = clipMintCardColors(),
            border = clipMintCardBorder(),
            shape = ClipMintCardShape
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Edit",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "Applied to every clip",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Text(
                    "Captions — burned in with active word highlight",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        "off" to "Off",
                        "bold" to "BOLD",
                        "punch" to "PUNCH",
                        "clean" to "Clean",
                        "comic" to "COMIC"
                    ).forEach { (id, label) ->
                        ClipMintPillChip(
                            selected = captionPreset == id,
                            onClick = { updateEdit(editDefaults.copy(captionPreset = id)) },
                            label = { Text(label, fontWeight = if (id == "bold" || id == "punch") FontWeight.Black else FontWeight.Medium) },
                            modifier = Modifier.testTag("create_caption_preset_$id")
                        )
                    }
                }

                Text("Font", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ClipMintPillChip(
                        selected = captionFont.isBlank(),
                        onClick = { updateEdit(editDefaults.copy(captionFont = "")) },
                        label = { Text("Style's own") }
                    )
                    MediaLibraryManager.BUILT_IN_FONTS.forEach { font ->
                        ClipMintPillChip(
                            selected = captionFont == font,
                            onClick = { updateEdit(editDefaults.copy(captionFont = font)) },
                            label = { Text(font) }
                        )
                    }
                }

                Text("Spoken word", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ClipMintPillChip(
                        selected = spokenWordColor.isBlank(),
                        onClick = { updateEdit(editDefaults.copy(spokenWordColor = "")) },
                        label = { Text("Style") }
                    )
                    MediaLibraryManager.SPOKEN_WORD_COLORS.forEach { (hex, _) ->
                        CreateColorDot(
                            hex = hex,
                            selected = spokenWordColor.equals(hex, ignoreCase = true),
                            onClick = { updateEdit(editDefaults.copy(spokenWordColor = hex)) }
                        )
                    }
                }

                Text("Other words", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ClipMintPillChip(
                        selected = otherWordsColor.isBlank(),
                        onClick = { updateEdit(editDefaults.copy(otherWordsColor = "")) },
                        label = { Text("Style") }
                    )
                    MediaLibraryManager.OTHER_WORD_COLORS.forEach { (hex, _) ->
                        CreateColorDot(
                            hex = hex,
                            selected = otherWordsColor.equals(hex, ignoreCase = true),
                            onClick = { updateEdit(editDefaults.copy(otherWordsColor = hex)) }
                        )
                    }
                }

                Text("Placement", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("Auto", "Top", "Middle", "Bottom").forEach { label ->
                        ClipMintPillChip(
                            selected = captionPlacementLabel == label,
                            onClick = { updateEdit(editDefaults.copy(captionPlacementLabel = label)) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("create_placement_${label.lowercase()}")
                        )
                    }
                }

                Text("Size", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("s" to "Small", "m" to "Medium", "l" to "Large", "xl" to "Huge").forEach { (id, label) ->
                        ClipMintPillChip(
                            selected = captionSize == id,
                            onClick = { updateEdit(editDefaults.copy(captionSize = id)) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("create_size_$id")
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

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
                        ClipMintPillChip(
                            selected = selectedLayoutMode == id,
                            onClick = { updateEdit(editDefaults.copy(layoutMode = id)) },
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                Text("Automatic edits", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)

                // 1. Cut quiet pauses and "um"s (default ON; sets cutPauses and cutFillers)
                CreateEditToggleRow(
                    title = "Cut quiet pauses and \"um\"s",
                    subtitle = "Removes dead air and filler words",
                    checked = editDefaults.cutPausesAndFillers,
                    testTag = "create_toggle_cut_pauses",
                    onCheckedChange = { updateEdit(editDefaults.copy(cutPausesAndFillers = it)) }
                )

                // 2. Punch in on emphasised lines (default ON)
                CreateEditToggleRow(
                    title = "Punch in on emphasised lines",
                    subtitle = "Subtle zoom on key lines",
                    checked = editDefaults.punchIns,
                    testTag = "create_toggle_punch_ins",
                    onCheckedChange = { updateEdit(editDefaults.copy(punchIns = it)) }
                )

                // 3. Show hook line over the first seconds (default ON)
                CreateEditToggleRow(
                    title = "Show hook line over the first seconds",
                    subtitle = "Displays the clip hook for ~2.6s at the start",
                    checked = editDefaults.showHookLine,
                    testTag = "create_toggle_hook_line",
                    onCheckedChange = { updateEdit(editDefaults.copy(showHookLine = it)) }
                )

                // 4. Keep clip title on top the whole time (default OFF)
                CreateEditToggleRow(
                    title = "Keep clip title on top the whole time",
                    subtitle = "Pins the clip title across the full clip",
                    checked = editDefaults.keepClipTitleOnTop,
                    testTag = "create_toggle_persistent_title",
                    onCheckedChange = { updateEdit(editDefaults.copy(keepClipTitleOnTop = it)) }
                )

                // 5. Emoji on key words (default OFF)
                CreateEditToggleRow(
                    title = "Emoji on key words",
                    subtitle = "Adds matching emojis next to key spoken words",
                    checked = editDefaults.showEmojis,
                    testTag = "create_auto_emojis_checkbox",
                    onCheckedChange = { updateEdit(editDefaults.copy(showEmojis = it)) }
                )

                // 6. Stock B-roll, never on stream videos (default OFF; needs Pexels or Pixabay key)
                CreateEditToggleRow(
                    title = "Stock B-roll",
                    subtitle = when {
                        isStreamSelected -> "Never used on stream videos"
                        !hasStockKeys -> "Needs a Pexels or Pixabay key in Settings"
                        else -> "Adds a short cutaway clip (never on streams)"
                    },
                    checked = editDefaults.autoBRoll && !isStreamSelected && hasStockKeys,
                    enabled = !isStreamSelected && hasStockKeys,
                    testTag = "create_toggle_broll",
                    onCheckedChange = { updateEdit(editDefaults.copy(autoBRoll = it)) }
                )

                // 7. Logo in the corner (shown only if a logo exists)
                val currentLogoPath = savedLogoPath
                val logoExists = !currentLogoPath.isNullOrBlank() && File(currentLogoPath).exists()
                if (logoExists && currentLogoPath != null) {
                    CreateEditToggleRow(
                        title = "Logo in the corner",
                        subtitle = File(currentLogoPath).name,
                        checked = editDefaults.showLogo,
                        testTag = "create_toggle_logo",
                        onCheckedChange = { updateEdit(editDefaults.copy(showLogo = it)) }
                    )
                    if (editDefaults.showLogo) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            listOf(
                                "top_left" to "Top L",
                                "top_right" to "Top R",
                                "bottom_left" to "Bot L",
                                "bottom_right" to "Bot R"
                            ).forEach { (id, lbl) ->
                                ClipMintPillChip(
                                    selected = editDefaults.logoCorner == id,
                                    onClick = { updateEdit(editDefaults.copy(logoCorner = id)) },
                                    label = { Text(lbl) },
                                    modifier = Modifier.testTag("create_logo_corner_$id")
                                )
                            }
                        }
                    }
                }
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    OutlinedButton(
                        onClick = {
                            logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        shape = CircleShape,
                        border = clipMintCardBorder(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("create_pick_logo_button")
                    ) {
                        Text(if (logoExists) "Change logo" else "Add logo")
                    }
                    if (logoExists && currentLogoPath != null) {
                        TextButton(
                            onClick = {
                                runCatching { File(currentLogoPath).delete() }
                                savedLogoPath = MediaLibraryManager.listLogos(localCtx).firstOrNull()?.absolutePath
                                updateEdit(editDefaults.copy(logoPath = savedLogoPath, showLogo = savedLogoPath != null && editDefaults.showLogo))
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Remove", color = StatusErr)
                        }
                    }
                }

                // 8. Background music from my music folder (default OFF; Low/Medium/High when ON)
                CreateEditToggleRow(
                    title = "Background music",
                    subtitle = when {
                        !editDefaults.musicEnabled -> "Off — no music added"
                        musicTrackCount == 0 -> "Music folder is empty — pick a folder below"
                        else -> "$musicTrackCount track(s) in your music folder"
                    },
                    checked = editDefaults.musicEnabled,
                    testTag = "create_toggle_music",
                    onCheckedChange = { updateEdit(editDefaults.copy(musicEnabled = it)) }
                )
                if (editDefaults.musicEnabled) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("low" to "Low", "medium" to "Medium", "high" to "High").forEach { (id, lbl) ->
                            ClipMintPillChip(
                                selected = editDefaults.musicLevel.equals(id, ignoreCase = true),
                                onClick = { updateEdit(editDefaults.copy(musicLevel = id)) },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("create_music_level_$id")
                            )
                        }
                        OutlinedButton(
                            onClick = { musicFolderPicker.launch(null) },
                            shape = CircleShape,
                            border = clipMintCardBorder(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier.heightIn(min = 48.dp).testTag("create_pick_music_folder_button")
                        ) {
                            Text(if (musicTrackCount > 0) "Add music" else "Music folder")
                        }
                    }
                }

                // 9. Sound effects (default OFF)
                CreateEditToggleRow(
                    title = "Sound effects",
                    subtitle = "Adds subtle pops/whooshes on edits",
                    checked = editDefaults.addSfx,
                    testTag = "create_toggle_sfx",
                    onCheckedChange = { updateEdit(editDefaults.copy(addSfx = it)) }
                )

                // 10. Reaction on the big moment (default OFF)
                CreateEditToggleRow(
                    title = "Reaction on the big moment",
                    subtitle = "Shows a reaction badge at the clip's peak",
                    checked = editDefaults.reactionOnBigMoment,
                    testTag = "create_toggle_reaction",
                    onCheckedChange = { updateEdit(editDefaults.copy(reactionOnBigMoment = it)) }
                )
                if (editDefaults.reactionOnBigMoment) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        MediaLibraryManager.REACTION_PRESETS.filter { it.emoji.isNotEmpty() }.forEach { preset ->
                            ClipMintPillChip(
                                selected = editDefaults.reactionEmoji == preset.emoji,
                                onClick = { updateEdit(editDefaults.copy(reactionEmoji = preset.emoji)) },
                                label = { Text("${preset.emoji} ${preset.label}") }
                            )
                        }
                    }
                }

                // 11. Start each clip with its loudest moment (default ON; skip if already opens on it)
                CreateEditToggleRow(
                    title = "Start each clip with its loudest moment",
                    subtitle = "Prepends a 2s peak teaser (skips if clip already opens on it)",
                    checked = editDefaults.replayOpener,
                    testTag = "create_toggle_loudest_opener",
                    onCheckedChange = { updateEdit(editDefaults.copy(replayOpener = it)) }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                // 12. Voices louder than the game (FFmpeg speech boost)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Voices louder than the game", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Boosts spoken dialogue over background music and game audio",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf("off" to "Off", "little" to "A little", "lot" to "A lot").forEach { (id, lbl) ->
                            ClipMintPillChip(
                                selected = editDefaults.voiceBoostLevel.equals(id, ignoreCase = true),
                                onClick = { updateEdit(editDefaults.copy(voiceBoostLevel = id)) },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("create_voice_boost_$id")
                            )
                        }
                    }
                }
            }
        }

        val currentDefaultLook = editDefaults.toClipEditOptions(
            aspectRatio = effectiveAspectRatio,
            isStreamContent = isStreamSelected,
            hasStockKeys = hasStockKeys,
            resolvedLogoPath = resolvedLogoPath
        ).copy(languageCode = language.code)

        if (showMeteredDialog) {
            AlertDialog(
                onDismissRequest = { showMeteredDialog = false },
                containerColor = MaterialTheme.colorScheme.surface,
                title = { Text("Mobile data warning") },
                text = {
                    Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        Text("You are on a metered connection. Downloading a long video may use significant mobile data. Continue?")
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showMeteredDialog = false
                            when (pendingMeteredAction) {
                                "captions_only" -> onBurnCaptionsOnly(
                                    urlInput.trim(),
                                    false,
                                    quality,
                                    language,
                                    effectiveAspectRatio,
                                    currentDefaultLook,
                                    selectedSrtUri?.toString()
                                )
                                "start" -> onStartRun(
                                    urlInput.trim(),
                                    false,
                                    quality,
                                    language,
                                    selectedSrtUri?.toString()
                                )
                                else -> onGenerateShorts(
                                    urlInput.trim(),
                                    false,
                                    quality,
                                    language,
                                    promptText,
                                    selectedKind,
                                    effectiveAspectRatio,
                                    effectiveClipCount,
                                    currentDefaultLook,
                                    selectedSrtUri?.toString()
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Download anyway") }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showMeteredDialog = false },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) { Text("Cancel") }
                }
            )
        }

        // LIVE PREVIEW CARD
        CreatePreviewCard(
            effectiveAspectRatio = effectiveAspectRatio,
            effectiveKind = effectiveKind,
            effectiveClipCount = effectiveClipCount,
            promptCountWins = promptCountWins,
            promptParsed = promptParsed,
            editDefaults = editDefaults,
            quality = quality,
            resolvedLogoPath = resolvedLogoPath,
            hasStockKeys = hasStockKeys,
            languageCode = language.code,
            captionsOnly = captionsOnly
        )

        // 3. RENDER CARD (Quality, spoken language, main red button)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = clipMintCardColors(),
            border = clipMintCardBorder(),
            shape = ClipMintCardShape
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                NumberedSectionHeader(number = 3, title = "Render")

                Text("Quality", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    VideoQuality.entries.forEach { q ->
                        ClipMintPillChip(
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
                        shape = ClipMintInputShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor()
                    )
                    ExposedDropdownMenu(
                        expanded = langMenuExpanded,
                        onDismissRequest = { langMenuExpanded = false },
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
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

                // Main red button
                Button(
                    onClick = {
                        val local = selectedLocalUri
                        if (captionsOnly) {
                            if (local != null) {
                                onBurnCaptionsOnly(
                                    local.toString(),
                                    true,
                                    quality,
                                    language,
                                    effectiveAspectRatio,
                                    currentDefaultLook,
                                    selectedSrtUri?.toString()
                                )
                            } else if (onIsMeteredNetwork()) {
                                pendingMeteredAction = "captions_only"
                                showMeteredDialog = true
                            } else {
                                onBurnCaptionsOnly(
                                    urlInput.trim(),
                                    false,
                                    quality,
                                    language,
                                    effectiveAspectRatio,
                                    currentDefaultLook,
                                    selectedSrtUri?.toString()
                                )
                            }
                        } else if (local != null) {
                            onGenerateShorts(
                                local.toString(),
                                true,
                                quality,
                                language,
                                promptText,
                                selectedKind,
                                effectiveAspectRatio,
                                effectiveClipCount,
                                currentDefaultLook,
                                selectedSrtUri?.toString()
                            )
                        } else if (onIsMeteredNetwork()) {
                            pendingMeteredAction = "generate"
                            showMeteredDialog = true
                        } else {
                            onGenerateShorts(
                                urlInput.trim(),
                                false,
                                quality,
                                language,
                                promptText,
                                selectedKind,
                                effectiveAspectRatio,
                                effectiveClipCount,
                                currentDefaultLook,
                                selectedSrtUri?.toString()
                            )
                        }
                    },
                    enabled = canStart && !rankingInProgress && !isRendering,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentRed,
                        contentColor = Color.White,
                        disabledContainerColor = AccentRed.copy(alpha = 0.35f),
                        disabledContentColor = Color.White.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .testTag("create_generate_shorts_button"),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    if (pipeline.isActive || rankingInProgress || isRendering) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = Color.White
                        )
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    }
                    Spacer(Modifier.width(8.dp))
                    val countLabel = when {
                        effectiveClipCount != null && promptCountWins -> "$effectiveClipCount from prompt"
                        effectiveClipCount != null -> "$effectiveClipCount"
                        else -> "Auto"
                    }
                    Text(
                        text = when {
                            captionsOnly && isRendering -> "Burning captions..."
                            captionsOnly && pipeline.isActive -> "Preparing captions..."
                            captionsOnly -> "Burn captions (whole video)"
                            isRendering -> "Rendering Shorts..."
                            pipeline.isActive || rankingInProgress -> "Generating Shorts..."
                            else -> "Generate Shorts ($countLabel • $effectiveAspectRatio)"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                // Secondary step-by-step button
                OutlinedButton(
                    onClick = {
                        val local = selectedLocalUri
                        if (local != null) {
                            onStartRun(local.toString(), true, quality, language, selectedSrtUri?.toString())
                        } else if (onIsMeteredNetwork()) {
                            pendingMeteredAction = "start"
                            showMeteredDialog = true
                        } else {
                            onStartRun(urlInput.trim(), false, quality, language, selectedSrtUri?.toString())
                        }
                    },
                    enabled = canStart,
                    border = clipMintCardBorder(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("create_start_phase2_button"),
                    shape = RoundedCornerShape(12.dp)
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
            }
        }

        // Inline Render Status Section inside Create tab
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
                        else -> MaterialTheme.colorScheme.surface
                    }
                ),
                border = BorderStroke(
                    1.dp,
                    when {
                        isDoneStatus -> StatusOk.copy(alpha = 0.45f)
                        isErrorStatus && !isRendering -> StatusErr.copy(alpha = 0.45f)
                        else -> MaterialTheme.colorScheme.outline
                    }
                ),
                shape = ClipMintCardShape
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
                                strokeWidth = 2.dp,
                                color = AccentRed
                            )
                            isDoneStatus -> Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusOk)
                            isErrorStatus -> Icon(Icons.Filled.Error, contentDescription = null, tint = StatusErr)
                            else -> Icon(Icons.Filled.Subtitles, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary)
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
                            color = AccentRed,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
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
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("create_render_stop_button"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusErr),
                                border = BorderStroke(1.dp, StatusErr.copy(alpha = 0.6f))
                            ) {
                                Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Stop render")
                            }
                        }
                        if (isDoneStatus || (rankingStatus?.contains("Your Clips", ignoreCase = true) == true) ||
                            (rankingStatus?.contains("Your clips", ignoreCase = true) == true)
                        ) {
                            Button(
                                onClick = onOpenClipsTab,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("create_open_clips_button")
                            ) {
                                Text("Open Your clips")
                            }
                        }
                    }
                }
            }
        }

        if (selectedSrtUri == null && !settings.hasKeyFor(AiProvider.GROQ) && !settings.hasKeyFor(AiProvider.GEMINI)) {
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(
                    text = "Add a Groq or Gemini key in Settings (or upload an .SRT file)",
                    color = MaterialTheme.colorScheme.tertiary
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    }
}

@Composable
private fun CreateEditToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (enabled) 1f else 0.6f)
            )
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentRed,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier.testTag(testTag)
        )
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
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.outline,
                    shape = CircleShape
                )
                .padding(3.dp)
                .clip(CircleShape)
                .background(swatch)
        )
    }
}
