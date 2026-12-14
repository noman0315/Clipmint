package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.example.core.media.TranscriptWord
import com.example.core.ranking.HighlightRanker
import com.example.core.ranking.PromptParser
import com.example.core.render.ClipRenderer
import com.example.data.local.ClipEntity
import com.example.data.model.ClipEditOptions
import com.example.ui.theme.StatusErr
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipPlayerScreen(
    clip: ClipEntity,
    editOptions: ClipEditOptions,
    clipWords: List<TranscriptWord>,
    isRendering: Boolean,
    renderMessage: String?,
    isFetchingBRoll: Boolean,
    bRollStatus: String?,
    hasStockKeys: Boolean,
    onEditOptionsChange: (ClipEditOptions) -> Unit,
    onFetchBRoll: (String) -> Unit,
    onReRender: (clip: ClipEntity, options: ClipEditOptions) -> Unit,
    onBoostClip: (clip: ClipEntity) -> Unit,
    onSaveToGallery: (clip: ClipEntity, onResult: (String) -> Unit) -> Unit,
    onDelete: (clip: ClipEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val file = remember(clip.filePath) { File(clip.filePath) }
    var muted by remember { mutableStateOf(false) }

    val exoPlayer = remember(clip.filePath) {
        ExoPlayer.Builder(context).build().apply {
            if (file.exists()) {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                playWhenReady = true
            }
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("#${clip.rank} • ${HighlightRanker.gradeForScore(clip.finalScore)}") },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("player_back_button")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = {
                        muted = !muted
                        exoPlayer.volume = if (muted) 0f else 1f
                    }) {
                        Icon(
                            imageVector = if (muted) Icons.AutoMirrored.Filled.VolumeOff
                            else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = if (muted) "Unmute" else "Mute"
                        )
                    }
                    IconButton(
                        onClick = {
                            onDelete(clip)
                            onBack()
                        },
                        modifier = Modifier.testTag("player_delete_button")
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete clip", tint = StatusErr)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (file.exists()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .aspectRatio(
                            when (editOptions.aspectRatio) {
                                "16:9" -> 16f / 9f
                                "1:1" -> 1f
                                "4:5" -> 4f / 5f
                                else -> 9f / 14f
                            },
                            matchHeightConstraintsFirst = true
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .align(Alignment.CenterHorizontally)
                ) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                player = exoPlayer
                                useController = true
                            }
                        }
                    )
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .padding(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "Clip not rendered yet. Configure edits below and tap Apply edits & re-render.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }

            Text(
                text = clip.title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "${PromptParser.formatSeconds(clip.startSeconds)} – ${PromptParser.formatSeconds(clip.endSeconds)} • Layout: ${clip.layout} • Score ${clip.finalScore}/100",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = clip.reason,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!renderMessage.isNullOrBlank()) {
                Text(
                    text = renderMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Mobile-friendly Save / Share / Boost action bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (file.exists()) {
                    OutlinedButton(
                        onClick = {
                            onSaveToGallery(clip) { msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("player_save_button")
                    ) {
                        Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
                    }
                    OutlinedButton(
                        onClick = {
                            val shareIntent = ClipRenderer.buildShareIntent(context, file, clip.title)
                            context.startActivity(
                                android.content.Intent.createChooser(shareIntent, "Share clip")
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("player_share_button")
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Share")
                    }
                }
                Button(
                    onClick = { onBoostClip(clip) },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("player_boost_button")
                ) {
                    Icon(Icons.Filled.RocketLaunch, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Boost")
                }
            }

            // Phase 5 Full Editing Tools Card
            ClipEditorCard(
                clip = clip,
                options = editOptions,
                clipWords = clipWords,
                isRendering = isRendering,
                renderMessage = renderMessage,
                isFetchingBRoll = isFetchingBRoll,
                bRollStatus = bRollStatus,
                hasStockKeys = hasStockKeys,
                onOptionsChange = onEditOptionsChange,
                onFetchBRoll = onFetchBRoll,
                onApplyAndRender = { onReRender(clip, editOptions) }
            )
        }
    }
}
