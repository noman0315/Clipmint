package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.ranking.PromptParser
import com.example.core.render.BatchZipExporter
import com.example.core.render.ClipCardExtras
import com.example.core.render.ClipRenderer
import com.example.core.render.ClipThumbnailLoader
import com.example.data.local.ClipEntity
import com.example.ui.theme.AccentRed
import com.example.ui.theme.ClipMintCardShape
import com.example.ui.theme.StatusErr
import com.example.ui.theme.StatusOk
import com.example.ui.theme.StatusWarn
import com.example.ui.theme.clipMintCardBorder
import com.example.ui.theme.clipMintCardColors
import java.io.File

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    if (cm != null) {
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipGridCard(
    clip: ClipEntity,
    isThisRendering: Boolean,
    anyRendering: Boolean,
    renderMessage: String?,
    onRenderClip: (ClipEntity) -> Unit,
    onPlayClip: (ClipEntity) -> Unit,
    onBoostClip: (ClipEntity) -> Unit,
    onSaveToGallery: (ClipEntity, (String) -> Unit) -> Unit,
    onDeleteClip: (ClipEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val file = remember(clip.filePath) { File(clip.filePath) }
    val isRendered = clip.filePath.isNotBlank() && file.exists()
    val durationSec = (clip.endSeconds - clip.startSeconds).coerceAtLeast(0.0)
    val durationLabel = remember(durationSec) { PromptParser.formatSeconds(durationSec) }

    var thumbnail by remember(clip.id, clip.filePath, isRendered) { mutableStateOf<Bitmap?>(null) }
    var thumbLoaded by remember(clip.id, clip.filePath, isRendered) { mutableStateOf(false) }
    var extras by remember(clip.id, clip.runId, clip.title, clip.reason) {
        mutableStateOf(ClipCardExtras())
    }

    LaunchedEffect(clip.id, clip.filePath, isRendered) {
        thumbnail = ClipThumbnailLoader.loadThumbnail(context, clip)
        thumbLoaded = true
    }

    LaunchedEffect(clip.id, clip.runId, clip.filePath) {
        extras = ClipThumbnailLoader.loadExtras(context, clip)
    }

    val scoreColor = when {
        clip.finalScore >= 85 -> StatusOk
        clip.finalScore >= 70 -> MaterialTheme.colorScheme.tertiary
        clip.finalScore >= 55 -> StatusWarn
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    val copyTitleText = extras.boostTitle.ifBlank { clip.title }
    val copyDescText = extras.boostDescription.ifBlank {
        buildString {
            append(clip.title)
            if (extras.hookLine.isNotBlank() && extras.hookLine != clip.title) {
                append("\n")
                append(extras.hookLine)
            } else if (clip.reason.isNotBlank()) {
                append("\n")
                append(clip.reason)
            }
        }
    }
    val copyTagsText = remember(extras.tags, clip.title, clip.reason, clip.layout) {
        val list = extras.tags.ifEmpty {
            BatchZipExporter.buildSmartHashtags(clip.title, clip.reason, clip.layout)
        }
        list.joinToString(" ")
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("clip_card_${clip.id}"),
        colors = clipMintCardColors(),
        border = clipMintCardBorder(),
        shape = ClipMintCardShape
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 1. Real video thumbnail with rank/score overlay (top) and duration (bottom)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(9f / 14f)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF222222), Color(0xFF121212))
                        )
                    )
                    .clickable {
                        if (isRendered) onPlayClip(clip)
                        else if (!anyRendering) onRenderClip(clip)
                    }
            ) {
                val bmp = thumbnail
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Thumbnail for ${clip.title}",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!thumbLoaded) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.White.copy(alpha = 0.55f)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.VideoFile,
                                contentDescription = "No thumbnail preview",
                                tint = Color.White.copy(alpha = 0.35f),
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }

                // Subtle top & bottom gradient scrims for crisp badge legibility
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .align(Alignment.TopCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f))
                            )
                        )
                )

                // Top-left rank badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(AccentRed)
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "#${clip.rank}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                // Top-right score badge
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.72f))
                        .padding(horizontal = 7.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = "${clip.finalScore}/100",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = scoreColor
                    )
                }

                // Center play/render indicator when unrendered or subtle play overlay
                if (isThisRendering) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.68f))
                            .padding(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = Color.White
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isRendered) Icons.Filled.PlayArrow else Icons.Filled.MovieCreation,
                            contentDescription = if (isRendered) "Play clip" else "Render clip",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Bottom-left status / detected layout pill
                val layoutBadgeText = remember(clip.layout) {
                    com.example.core.render.FaceLayoutAnalyzer.displayLabelForMode(clip.layout)
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 6.dp, bottom = 6.dp, end = 52.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isRendered) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.78f))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Draft",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                color = StatusWarn
                            )
                        }
                    }
                    if (isRendered || (clip.layout.isNotBlank() && clip.layout != "auto")) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.Black.copy(alpha = 0.78f))
                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                .testTag("clip_layout_badge_${clip.id}")
                        ) {
                            Text(
                                text = layoutBadgeText,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.90f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Bottom-right duration overlay
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = durationLabel,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }
            }

            // 2. Details below thumbnail
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Title
                Text(
                    text = clip.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )

                // Hook line
                if (extras.hookLine.isNotBlank()) {
                    Text(
                        text = "\"${extras.hookLine}\"",
                        style = MaterialTheme.typography.labelSmall,
                        fontStyle = FontStyle.Italic,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 14.sp
                    )
                }

                // Small 2x2 score bars
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MiniScoreBar("Hook", clip.hookScore, Modifier.weight(1f))
                        MiniScoreBar("Mom.", clip.momentScore, Modifier.weight(1f))
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MiniScoreBar("Eng.", clip.energyScore, Modifier.weight(1f))
                        MiniScoreBar("Pace", clip.paceScore, Modifier.weight(1f))
                    }
                }

                // 2-line reason
                Text(
                    text = clip.reason.ifBlank { "Strong highlight moment." },
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (isThisRendering && !renderMessage.isNullOrBlank()) {
                    Text(
                        text = renderMessage,
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))

                // Copy buttons: Copy title, Copy description, Copy tags
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    MiniCopyRow(
                        label = "Copy title",
                        testTag = "clip_copy_title_${clip.id}",
                        onClick = { copyToClipboard(context, "Title", copyTitleText) }
                    )
                    MiniCopyRow(
                        label = "Copy description",
                        testTag = "clip_copy_desc_${clip.id}",
                        onClick = { copyToClipboard(context, "Description", copyDescText) }
                    )
                    MiniCopyRow(
                        label = "Copy tags",
                        testTag = "clip_copy_tags_${clip.id}",
                        onClick = { copyToClipboard(context, "Tags", copyTagsText) }
                    )
                }

                // Primary action button (Play/Edit or Render)
                if (isRendered) {
                    Button(
                        onClick = { onPlayClip(clip) },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentRed,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("clip_play_${clip.id}")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "Play / Edit",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    OutlinedButton(
                        onClick = { onRenderClip(clip) },
                        enabled = !anyRendering,
                        shape = RoundedCornerShape(10.dp),
                        border = clipMintCardBorder(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("clip_render_${clip.id}")
                    ) {
                        if (isThisRendering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(Icons.Filled.MovieCreation, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (isThisRendering) "Rendering..." else "Render",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Secondary actions wrap cleanly with guaranteed >= 48dp touch targets
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalArrangement = Arrangement.Center
                ) {
                    IconButton(
                        onClick = { onBoostClip(clip) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("clip_boost_${clip.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RocketLaunch,
                            contentDescription = "Boost & Post",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    if (isRendered) {
                        IconButton(
                            onClick = {
                                onSaveToGallery(clip) { msg ->
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clip_save_${clip.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SaveAlt,
                                contentDescription = "Save to gallery",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                runCatching {
                                    val intent = ClipRenderer.buildShareIntent(context, file, clip.title)
                                    context.startActivity(Intent.createChooser(intent, "Share clip"))
                                }.onFailure {
                                    Toast.makeText(context, "Could not share clip.", Toast.LENGTH_SHORT).show()
                                }
                            },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("clip_share_${clip.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Share,
                                contentDescription = "Share clip",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    IconButton(
                        onClick = { onDeleteClip(clip) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("clip_delete_${clip.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete clip",
                            tint = StatusErr,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniScoreBar(label: String, value: Int, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$value",
                fontSize = 9.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
        LinearProgressIndicator(
            progress = { (value / 100f).coerceIn(0f, 1f) },
            color = when {
                value >= 80 -> StatusOk
                value >= 60 -> MaterialTheme.colorScheme.tertiary
                else -> StatusWarn
            },
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f),
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}

@Composable
private fun MiniCopyRow(
    label: String,
    testTag: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(13.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
