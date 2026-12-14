package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ranking.HighlightRanker
import com.example.core.ranking.PromptParser
import com.example.core.render.ClipRenderer
import com.example.data.local.ClipEntity
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn
import java.io.File

private enum class ClipSortMode(val label: String) {
    RANKED("Ranked"),
    HOOK("Strongest hook"),
    ENERGY("Most energy"),
    SHORTEST("Shortest")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipsScreen(
    clips: List<ClipEntity>,
    runCount: Int,
    renderingClipId: Long?,
    renderMessage: String?,
    onRenderClip: (ClipEntity) -> Unit,
    onPlayClip: (ClipEntity) -> Unit,
    onSaveToGallery: (ClipEntity, (String) -> Unit) -> Unit,
    onDeleteClip: (ClipEntity) -> Unit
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
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(text = "Your Clips", style = MaterialTheme.typography.headlineLarge)
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    label = { Text("Search clips") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ClipSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) }
                        )
                    }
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
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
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
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = "#${clip.rank}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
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
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = "${PromptParser.formatSeconds(clip.startSeconds)} – ${PromptParser.formatSeconds(clip.endSeconds)} (${(clip.endSeconds - clip.startSeconds).toInt()}s)" +
                            if (isRendered) " • Rendered (${clip.layout})" else " • Not rendered yet",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isRendered) StatusOk else MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Text(
                        text = clip.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    ScoreBarRow("Hook", clip.hookScore)
                    ScoreBarRow("Moment", clip.momentScore)
                    ScoreBarRow("Energy", clip.energyScore)
                    ScoreBarRow("Pace", clip.paceScore)

                    if (isThisRendering && !renderMessage.isNullOrBlank()) {
                        Text(
                            text = renderMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                                Text("Play")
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
private fun ScoreBarRow(label: String, value: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(56.dp)
        )
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(4.dp))
        )
        Text(
            text = "$value",
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(26.dp),
            textAlign = TextAlign.End
        )
    }
}
