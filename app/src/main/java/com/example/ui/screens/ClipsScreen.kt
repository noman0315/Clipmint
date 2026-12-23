package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ranking.HighlightRanker
import com.example.core.ranking.PromptParser
import com.example.core.render.BatchZipExporter
import com.example.core.render.ClipRenderer
import com.example.data.local.ClipEntity
import com.example.ui.theme.AccentRed
import com.example.ui.theme.ClipMintBrandHeader
import com.example.ui.theme.ClipMintCardShape
import com.example.ui.theme.ClipMintInputShape
import com.example.ui.theme.ClipMintPillChip
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn
import com.example.ui.theme.clipMintCardBorder
import com.example.ui.theme.clipMintCardColors
import java.io.File

private enum class ClipSortMode(val label: String) {
    RANKED("Ranked"),
    HOOK("Best hook"),
    ENERGY("Energy"),
    SHORTEST("Shortest")
}

@Composable
fun ClipsScreen(
    clips: List<ClipEntity>,
    runCount: Int,
    renderingClipId: Long?,
    renderMessage: String?,
    onRenderClip: (ClipEntity) -> Unit,
    onPlayClip: (ClipEntity) -> Unit,
    onBoostClip: (ClipEntity) -> Unit,
    onSaveToGallery: (ClipEntity, (String) -> Unit) -> Unit,
    onDeleteClip: (ClipEntity) -> Unit,
    onRenderAllPending: () -> Unit = {},
    batchZipInProgress: Boolean = false,
    batchZipMessage: String? = null,
    lastBatchZipFile: File? = null,
    onDownloadAllZip: (List<ClipEntity>) -> Unit = {}
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(ClipSortMode.RANKED) }

    val filtered = remember(clips, searchQuery, sortMode) {
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) clips
        else clips.filter {
            it.title.lowercase().contains(q) || it.reason.lowercase().contains(q)
        }
        when (sortMode) {
            ClipSortMode.RANKED -> matched.sortedByDescending { it.finalScore }
            ClipSortMode.HOOK -> matched.sortedByDescending { it.hookScore }
            ClipSortMode.ENERGY -> matched.sortedByDescending { it.energyScore }
            ClipSortMode.SHORTEST -> matched.sortedBy { it.endSeconds - it.startSeconds }
        }
    }

    if (clips.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.VideoLibrary,
                    contentDescription = "Your Clips",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text(
                text = stringResource(R.string.clips_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 16.dp)
            )
            Text(
                text = "Rank highlights from a transcript in Create to see scored clips here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                text = "$runCount runs saved",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 14.dp)
            )
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ClipMintBrandHeader(
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Your clips", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        text = "${filtered.size} clip(s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    placeholder = { Text("Search clips...") },
                    singleLine = true,
                    shape = ClipMintInputShape,
                    modifier = Modifier.fillMaxWidth()
                )
                // Single-row swipeable pill sort chips
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(ClipSortMode.entries) { mode ->
                        ClipMintPillChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
                }
                val pendingCount = remember(clips) {
                    clips.count { it.filePath.isBlank() || !File(it.filePath).exists() }
                }
                val renderedClips = remember(clips) {
                    clips.filter { it.filePath.isNotBlank() && File(it.filePath).exists() }
                        .sortedBy { it.rank }
                }
                if (pendingCount > 0) {
                    Button(
                        onClick = onRenderAllPending,
                        enabled = renderingClipId == null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("clips_render_pending_button")
                    ) {
                        Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (renderingClipId != null) "Rendering pending clips..."
                            else "Render pending ($pendingCount)"
                        )
                    }
                }
                if (renderedClips.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { onDownloadAllZip(renderedClips) },
                            enabled = !batchZipInProgress,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("clips_download_all_zip_button")
                        ) {
                            if (batchZipInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.FolderZip,
                                    contentDescription = "Download all clips as ZIP",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                if (batchZipInProgress) "Creating ZIP..."
                                else "Download all (${renderedClips.size}) • ZIP + .txt"
                            )
                        }
                        if (lastBatchZipFile != null && lastBatchZipFile.exists() && !batchZipInProgress) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        val intent = BatchZipExporter.buildZipShareIntent(
                                            context = context,
                                            zipFile = lastBatchZipFile,
                                            title = "ClipMint batch (${renderedClips.size} clips)"
                                        )
                                        context.startActivity(
                                            android.content.Intent.createChooser(intent, "Share clips ZIP")
                                        )
                                    }.onFailure {
                                        Toast.makeText(context, "Could not share ZIP.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("clips_share_zip_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Share,
                                    contentDescription = "Share batch ZIP",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
                if (batchZipMessage != null) {
                    Text(
                        text = batchZipMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (batchZipMessage.startsWith("Saved", ignoreCase = true)) StatusOk
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }
        }

        items(filtered, key = { it.id }) { clip ->
            val file = remember(clip.filePath) { File(clip.filePath) }
            val isRendered = clip.filePath.isNotBlank() && file.exists()
            val isThisRendering = renderingClipId == clip.id
            val grade = HighlightRanker.gradeForScore(clip.finalScore)
            val gradeColor = when {
                clip.finalScore >= 85 -> StatusOk
                clip.finalScore >= 70 -> MaterialTheme.colorScheme.primary
                clip.finalScore >= 55 -> StatusWarn
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = clipMintCardColors(),
                border = clipMintCardBorder(),
                shape = ClipMintCardShape
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(AccentRed)
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "#${clip.rank}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = androidx.compose.ui.graphics.Color.White
                                )
                            }
                            Text(
                                text = grade,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = gradeColor
                            )
                        }
                        Text(
                            text = "${clip.finalScore}/100",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Text(
                        text = clip.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    Text(
                        text = "${PromptParser.formatSeconds(clip.startSeconds)}–${PromptParser.formatSeconds(clip.endSeconds)} (${(clip.endSeconds - clip.startSeconds).toInt()}s)" +
                            if (isRendered) " • ${clip.layout}" else " • Not rendered",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isRendered) StatusOk else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = clip.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )

                    // Compact 2x2 score grid optimized for phone height
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CompactScoreBar("Hook", clip.hookScore, Modifier.weight(1f))
                        CompactScoreBar("Moment", clip.momentScore, Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CompactScoreBar("Energy", clip.energyScore, Modifier.weight(1f))
                        CompactScoreBar("Pace", clip.paceScore, Modifier.weight(1f))
                    }

                    if (isThisRendering && !renderMessage.isNullOrBlank()) {
                        Text(
                            text = renderMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isRendered) {
                            Button(
                                onClick = { onPlayClip(clip) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("clip_play_${clip.id}")
                            ) {
                                Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Edit / Play")
                            }
                            IconButton(
                                onClick = { onBoostClip(clip) },
                                modifier = Modifier.testTag("clip_boost_${clip.id}")
                            ) {
                                Icon(
                                    Icons.Filled.RocketLaunch,
                                    contentDescription = "Boost & Post",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            IconButton(
                                onClick = {
                                    onSaveToGallery(clip) { msg ->
                                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            ) {
                                Icon(Icons.Filled.SaveAlt, contentDescription = "Save to Movies/ClipMint")
                            }
                            IconButton(
                                onClick = {
                                    val intent = ClipRenderer.buildShareIntent(context, file, clip.title)
                                    context.startActivity(
                                        android.content.Intent.createChooser(intent, "Share clip")
                                    )
                                }
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = "Share clip")
                            }
                        } else {
                            Button(
                                onClick = { onRenderClip(clip) },
                                enabled = renderingClipId == null,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("clip_render_${clip.id}")
                            ) {
                                if (isThisRendering) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary
                                    )
                                } else {
                                    Icon(Icons.Filled.MovieCreation, null, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(if (isThisRendering) "Rendering..." else "Render clip")
                            }
                            IconButton(
                                onClick = { onBoostClip(clip) },
                                modifier = Modifier.testTag("clip_boost_${clip.id}")
                            ) {
                                Icon(
                                    Icons.Filled.RocketLaunch,
                                    contentDescription = "Boost & Post",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        IconButton(onClick = { onDeleteClip(clip) }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete clip", tint = StatusErr)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactScoreBar(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "$value",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold
            )
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(5.dp)
                .clip(RoundedCornerShape(4.dp))
        )
    }
}
