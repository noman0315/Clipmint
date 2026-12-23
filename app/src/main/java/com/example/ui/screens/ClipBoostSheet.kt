package com.example.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Circle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.core.boost.ClipBoostData
import com.example.core.render.ClipRenderer
import com.example.data.local.ClipEntity
import com.example.ui.theme.ClipMintPillChip
import com.example.ui.theme.StatusOk
import java.io.File

private enum class BoostPlatform(val id: String, val label: String) {
    YOUTUBE("youtube", "YT Shorts"),
    REELS("reels", "Reels"),
    TIKTOK("tiktok", "TikTok")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ClipBoostSheet(
    clip: ClipEntity,
    boost: ClipBoostData,
    isGenerating: Boolean,
    statusMessage: String?,
    onGenerate: () -> Unit,
    onUpdateBoost: (ClipBoostData) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedPlatform by rememberSaveable { mutableStateOf(BoostPlatform.YOUTUBE) }

    var viewsInput by remember(boost.views) { mutableStateOf(if (boost.views > 0) boost.views.toString() else "") }
    var likesInput by remember(boost.likes) { mutableStateOf(if (boost.likes > 0) boost.likes.toString() else "") }
    var commentsInput by remember(boost.comments) { mutableStateOf(if (boost.comments > 0) boost.comments.toString() else "") }

    val pack = when (selectedPlatform) {
        BoostPlatform.YOUTUBE -> boost.youtubeShorts
        BoostPlatform.REELS -> boost.instagramReels
        BoostPlatform.TIKTOK -> boost.tiktok
    }
    val isPosted = selectedPlatform.id in boost.postedPlatforms

    fun copy(label: String, text: String) {
        clipboard.setText(AnnotatedString(text))
        Toast.makeText(context, "$label copied", Toast.LENGTH_SHORT).show()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding()
                .imePadding()
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    Icons.Filled.RocketLaunch,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Boost & Post",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        clip.title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }

            Button(
                onClick = onGenerate,
                enabled = !isGenerating,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("boost_generate_button")
            ) {
                if (isGenerating) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Generating titles & SEO...")
                } else {
                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (boost.hasContent) "Regenerate packaging" else "Generate Shorts, Reels & TikTok copy")
                }
            }

            if (!statusMessage.isNullOrBlank()) {
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            // Wrapped platform chips
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                BoostPlatform.entries.forEach { p ->
                    val posted = p.id in boost.postedPlatforms
                    ClipMintPillChip(
                        selected = selectedPlatform == p,
                        onClick = { selectedPlatform = p },
                        leadingIcon = {
                            if (posted) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = "Posted",
                                    tint = StatusOk,
                                    modifier = Modifier.size(16.dp)
                                )
                            } else {
                                Icon(
                                    Icons.Outlined.Circle,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        },
                        label = { Text(p.label) },
                        modifier = Modifier.testTag("boost_tab_${p.id}")
                    )
                }
            }

            if (boost.hasContent) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Title / Hook", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(pack.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            }
                            IconButton(onClick = { copy("Title", pack.title) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy title")
                            }
                        }

                        if (pack.altTitles.isNotEmpty()) {
                            Text(
                                "Alt hooks: ${pack.altTitles.joinToString("  •  ")}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        HorizontalDivider()

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Caption / Description", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(pack.description, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = { copy("Caption", pack.description) }) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy caption")
                            }
                        }

                        if (pack.hashtags.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    pack.hashtagsLine(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { copy("Hashtags", pack.hashtagsLine()) }) {
                                    Icon(Icons.Filled.ContentCopy, contentDescription = "Copy hashtags")
                                }
                            }
                        }

                        if (pack.pinnedComment.isNotBlank()) {
                            Text(
                                "Pinned comment idea: ${pack.pinnedComment}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            "Best time: ${pack.bestTimeHint}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { copy("Full post", pack.fullCopyText()) },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy all")
                            }
                            Button(
                                onClick = {
                                    copy("${selectedPlatform.label} copy", pack.fullCopyText())
                                    val file = File(clip.filePath)
                                    if (file.exists()) {
                                        runCatching {
                                            val share = ClipRenderer.buildShareIntent(context, file, pack.fullCopyText())
                                            context.startActivity(
                                                Intent.createChooser(share, "Share to ${selectedPlatform.label}")
                                            )
                                        }.onFailure {
                                            Toast.makeText(context, "Could not share clip.", Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        Toast.makeText(context, "Render the clip first to share video.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("boost_share_button")
                            ) {
                                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share")
                            }
                        }
                    }
                }
            }

            // Mark posted toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Mark ${selectedPlatform.label} as posted",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        "Track which clips you already uploaded",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isPosted,
                    onCheckedChange = { checked ->
                        val next = if (checked) boost.postedPlatforms + selectedPlatform.id
                        else boost.postedPlatforms - selectedPlatform.id
                        onUpdateBoost(boost.copy(postedPlatforms = next))
                    }
                )
            }

            // "How your Shorts did" real stats log
            HorizontalDivider()
            Text(
                "How your Short did (optional log)",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = viewsInput,
                    onValueChange = { viewsInput = it.filter(Char::isDigit).take(9) },
                    label = { Text("Views") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = likesInput,
                    onValueChange = { likesInput = it.filter(Char::isDigit).take(8) },
                    label = { Text("Likes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = commentsInput,
                    onValueChange = { commentsInput = it.filter(Char::isDigit).take(7) },
                    label = { Text("Comments") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val eng = boost.engagementRatePercent
                Text(
                    text = if (boost.views > 0) String.format("Engagement: %.1f%%", eng)
                    else "Enter stats after posting to track performance.",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                OutlinedButton(
                    onClick = {
                        onUpdateBoost(
                            boost.copy(
                                views = viewsInput.toIntOrNull() ?: 0,
                                likes = likesInput.toIntOrNull() ?: 0,
                                comments = commentsInput.toIntOrNull() ?: 0,
                                updatedAtMillis = System.currentTimeMillis()
                            )
                        )
                        Toast.makeText(context, "Stats saved locally.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Save stats")
                }
            }
        }
    }
}
