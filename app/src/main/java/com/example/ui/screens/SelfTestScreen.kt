package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.media.WhisperTestResult
import com.example.data.model.SelfTestReport
import com.example.data.model.TranscriptionEngine
import com.example.ui.theme.ClipMintCardShape
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn
import com.example.ui.theme.clipMintCardBorder
import com.example.ui.theme.clipMintCardColors
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SelfTestScreen(
    report: SelfTestReport,
    isRunning: Boolean,
    ytDlpUpdating: Boolean,
    ytDlpUpdateStatus: String?,
    transcriptionEngine: TranscriptionEngine,
    hasGroqKey: Boolean,
    whisperTestResult: WhisperTestResult?,
    sampleDownloading: Boolean = false,
    onDownloadTestVideo: ((android.net.Uri) -> Unit, (String) -> Unit) -> Unit = { _, _ -> },
    onRunSelfTest: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onTestWhisper: () -> Unit,
    onBack: () -> Unit
) {
    var showRawLog by rememberSaveable { mutableStateOf(false) }
    var sampleStatusMsg by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Engine self-test") },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("self_test_back_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Summary Banner
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = clipMintCardColors(),
                border = clipMintCardBorder(),
                shape = ClipMintCardShape
            ) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Recommended renderer",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (isRunning) "Running checks..." else report.recommendedRenderer,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (report.checkedAtMillis > 0L) {
                            Text(
                                text = "Last checked: ${
                                    DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                                        .format(Date(report.checkedAtMillis))
                                }",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Action Buttons wrap cleanly on narrow widths / 130% font scale
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRunSelfTest,
                    enabled = !isRunning,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("run_self_test_button")
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (isRunning) "Testing..." else "Run self-test")
                }

                OutlinedButton(
                    onClick = onUpdateYtDlp,
                    enabled = !ytDlpUpdating,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("update_ytdlp_button")
                ) {
                    if (ytDlpUpdating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(if (ytDlpUpdating) "Updating..." else "Update yt-dlp")
                }
            }

            ytDlpUpdateStatus?.let { status ->
                Text(
                    text = status,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }

            // Whisper Transcription Check Card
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
                    Text(
                        text = "Transcription engine (Whisper)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    CheckRow(
                        label = transcriptionEngine.label,
                        passed = hasGroqKey || transcriptionEngine == TranscriptionEngine.GEMINI_AUDIO,
                        warnOnly = true,
                        detail = when {
                            transcriptionEngine == TranscriptionEngine.GEMINI_AUDIO ->
                                "Using Gemini Audio fallback (word timing is less accurate)."
                            hasGroqKey ->
                                "Groq key saved (Keystore encrypted). Ready for whisper-large-v3-turbo / whisper-large-v3."
                            else ->
                                "Groq API key not set yet. Paste your gsk_... key in Settings or switch to Gemini Audio."
                        }
                    )
                    if (whisperTestResult != null) {
                        when (whisperTestResult) {
                            is WhisperTestResult.Testing -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text("Testing Groq Whisper API...", style = MaterialTheme.typography.bodySmall)
                            }
                            is WhisperTestResult.Ready -> CheckRow(
                                label = "Groq Whisper API reachable",
                                passed = true,
                                detail = whisperTestResult.message
                            )
                            is WhisperTestResult.Error -> CheckRow(
                                label = "Groq Whisper check failed",
                                passed = false,
                                detail = whisperTestResult.message
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onTestWhisper,
                        enabled = whisperTestResult !is WhisperTestResult.Testing,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("test_whisper_button")
                    ) {
                        Text(
                            if (whisperTestResult is WhisperTestResult.Testing) "Testing Whisper..."
                            else "Test Groq Whisper"
                        )
                    }
                }
            }

            // Downloader Check Card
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
                    Text(
                        text = "Downloader engine (yt-dlp)",
                        style = MaterialTheme.typography.titleMedium
                    )
                    CheckRow(
                        label = "yt-dlp runtime initialized",
                        passed = report.ytDlpInitialized,
                        detail = if (report.ytDlpInitialized) {
                            "Version: ${report.ytDlpVersion.ifBlank { "ready" }}"
                        } else {
                            report.ytDlpError ?: "Not checked yet"
                        }
                    )
                }
            }

            // FFmpeg Capabilities Card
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
                    Text(
                        text = "Bundled FFmpeg checks",
                        style = MaterialTheme.typography.titleMedium
                    )
                    CheckRow(
                        label = "FFmpeg binary executable",
                        passed = report.ffmpegFound,
                        detail = if (report.ffmpegFound) {
                            report.ffmpegVersion.ifBlank { report.ffmpegPath }
                        } else {
                            report.ffmpegError ?: "Not checked yet"
                        }
                    )
                    CheckRow(
                        label = "subtitles filter (libass)",
                        passed = report.hasLibassSubtitles,
                        warnOnly = true,
                        detail = if (report.hasLibassSubtitles) "Available for burned-in ASS captions"
                        else "Missing — Media3 Transformer fallback will render captions"
                    )
                    CheckRow(
                        label = "ass filter",
                        passed = report.hasAssFilter,
                        warnOnly = true,
                        detail = if (report.hasAssFilter) "Available" else "Not reported in -filters"
                    )
                    CheckRow(
                        label = "h264_mediacodec encoder",
                        passed = report.hasH264MediaCodec,
                        warnOnly = true,
                        detail = if (report.hasH264MediaCodec) "Hardware H.264 encoding available"
                        else "Unavailable — software encoder will be used"
                    )
                    CheckRow(
                        label = "libx264 software encoder",
                        passed = report.hasLibx264,
                        warnOnly = true,
                        detail = if (report.hasLibx264) "Available as reliable fallback"
                        else "Not reported in -encoders"
                    )
                    CheckRow(
                        label = "Caption font burn test",
                        passed = report.resolvedCaptionFontFound,
                        warnOnly = !report.resolvedCaptionFontCheckDone,
                        detail = report.resolvedCaptionFontDetail
                    )
                }
            }

            // Sample test video download card (moved from Create screen)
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
                    Text(
                        text = "Sample test video",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Download a small public MP4 video to your phone so you can pick it under Local video in Create.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            onDownloadTestVideo(
                                { uri ->
                                    sampleStatusMsg = "Saved on device: ${uri.lastPathSegment ?: uri}"
                                },
                                { msg -> sampleStatusMsg = msg }
                            )
                        },
                        enabled = !sampleDownloading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("self_test_download_sample_video_button")
                    ) {
                        if (sampleDownloading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                        } else {
                            Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (sampleDownloading) "Downloading test video..." else "Download sample test video to phone")
                    }
                    sampleStatusMsg?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (status.startsWith("Saved", ignoreCase = true) || status.contains("saved", ignoreCase = true)) {
                                StatusOk
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }

            // Raw diagnostics expandable section
            if (report.rawDetails.isNotBlank()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = clipMintCardColors(),
                    border = clipMintCardBorder(),
                    shape = ClipMintCardShape
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showRawLog = !showRawLog }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Raw self-test log",
                                style = MaterialTheme.typography.titleSmall
                            )
                            Icon(
                                imageVector = if (showRawLog) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                contentDescription = "Toggle raw log"
                            )
                        }
                        AnimatedVisibility(visible = showRawLog) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = report.rawDetails,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun CheckRow(
    label: String,
    passed: Boolean,
    detail: String,
    warnOnly: Boolean = false
) {
    val icon = when {
        passed -> Icons.Filled.CheckCircle
        warnOnly -> Icons.Filled.Warning
        else -> Icons.Filled.Error
    }
    val tint = when {
        passed -> StatusOk
        warnOnly -> StatusWarn
        else -> StatusErr
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = if (passed) "Passed" else "Warning",
            tint = tint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
