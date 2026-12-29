package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.example.core.media.TranscriptWord
import com.example.core.ranking.HighlightRanker
import com.example.core.ranking.PromptParser
import com.example.data.local.ClipEntity
import com.example.data.model.ClipEditOptions
import com.example.ui.theme.AccentRed
import com.example.ui.theme.StatusErr
import java.io.File

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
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
    onApplyFrameToRun: (ClipEntity, ClipEditOptions, (String) -> Unit) -> Unit = { _, _, _ -> },
    onFetchBRoll: (String) -> Unit,
    onReRender: (clip: ClipEntity, options: ClipEditOptions) -> Unit,
    onBoostClip: (clip: ClipEntity) -> Unit,
    onSaveToGallery: (clip: ClipEntity, onResult: (String) -> Unit) -> Unit,
    onDelete: (clip: ClipEntity) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val file = remember(clip.filePath) { File(clip.filePath) }
    val hasVideo = file.exists() && file.length() > 0L

    var muted by rememberSaveable { mutableStateOf(false) }
    var isPlaying by rememberSaveable { mutableStateOf(true) }
    var activeTool by rememberSaveable { mutableStateOf<PlayerTool?>(null) }
    var showDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val exoPlayer = remember(clip.filePath) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            volume = if (muted) 0f else 1f
            if (file.exists()) {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                prepare()
                playWhenReady = isPlaying
            }
        }
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    val togglePlay: () -> Unit = {
        if (hasVideo) {
            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
        } else {
            Toast.makeText(context, "Render this clip first to play it.", Toast.LENGTH_SHORT).show()
        }
    }

    val toggleSound: () -> Unit = {
        muted = !muted
        exoPlayer.volume = if (muted) 0f else 1f
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete clip?") },
            text = {
                Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text("Remove \"${clip.title}\" permanently?")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(clip)
                        onBack()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusErr,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("player_confirm_delete_button")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDeleteConfirm = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    val renderRailButtons: @Composable () -> Unit = {
        RailButton(
            icon = if (isPlaying && hasVideo) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            label = if (isPlaying && hasVideo) "Pause" else "Play",
            testTag = "player_rail_play",
            onClick = togglePlay
        )
        RailButton(
            icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
            label = "Sound",
            tint = if (muted) Color.White.copy(alpha = 0.55f) else Color.White,
            testTag = "player_rail_sound",
            onClick = toggleSound
        )
        RailButton(
            icon = Icons.Filled.ContentCut,
            label = "Trim",
            active = activeTool == PlayerTool.TRIM,
            testTag = "player_rail_trim",
            onClick = { activeTool = PlayerTool.TRIM }
        )
        RailButton(
            icon = Icons.Filled.ClosedCaption,
            label = "Captions",
            active = activeTool == PlayerTool.CAPTIONS,
            testTag = "player_rail_captions",
            onClick = { activeTool = PlayerTool.CAPTIONS }
        )
        RailButton(
            icon = Icons.Filled.Crop,
            label = "Frame",
            active = activeTool == PlayerTool.FRAME,
            testTag = "player_rail_frame",
            onClick = { activeTool = PlayerTool.FRAME }
        )
        RailButton(
            icon = Icons.Filled.TextFields,
            label = "Text",
            active = activeTool == PlayerTool.TEXT,
            testTag = "player_rail_text",
            onClick = { activeTool = PlayerTool.TEXT }
        )
        RailButton(
            icon = Icons.Filled.ZoomIn,
            label = "Zoom",
            active = activeTool == PlayerTool.ZOOM,
            testTag = "player_rail_zoom",
            onClick = { activeTool = PlayerTool.ZOOM }
        )
        RailButton(
            icon = Icons.Filled.EmojiEmotions,
            label = "React",
            active = activeTool == PlayerTool.REACT,
            testTag = "player_rail_react",
            onClick = { activeTool = PlayerTool.REACT }
        )
        RailButton(
            icon = Icons.Filled.RocketLaunch,
            label = "Boost",
            tint = MaterialTheme.colorScheme.tertiary,
            testTag = "player_rail_boost",
            onClick = { onBoostClip(clip) }
        )
        RailButton(
            icon = Icons.Filled.SaveAlt,
            label = "Save",
            testTag = "player_rail_save",
            onClick = {
                if (hasVideo) {
                    onSaveToGallery(clip) { msg ->
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    }
                } else {
                    Toast.makeText(context, "Render this clip first to save it.", Toast.LENGTH_SHORT).show()
                }
            }
        )
        RailButton(
            icon = Icons.Filled.Delete,
            label = "Delete",
            tint = StatusErr,
            testTag = "player_rail_delete",
            onClick = { showDeleteConfirm = true }
        )
    }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        val isLandscape = maxWidth > maxHeight
        val videoSurface: @Composable (Modifier) -> Unit = { m ->
            if (hasVideo) {
                AndroidView(
                    modifier = m.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = togglePlay
                    ),
                    factory = { ctx ->
                        PlayerView(ctx).apply {
                            player = exoPlayer
                            useController = false
                            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                            setBackgroundColor(android.graphics.Color.BLACK)
                        }
                    },
                    update = { view ->
                        if (view.player !== exoPlayer) view.player = exoPlayer
                    }
                )
            } else {
                Box(
                    modifier = m.padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Clip not rendered yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Use the edit tools on the right or tap Render now.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.72f),
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = { onReRender(clip, editOptions) },
                        enabled = !isRendering,
                        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
                        shape = CircleShape,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        if (isRendering) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (isRendering) "Rendering..." else "Render clip")
                    }
                }
            }
        }
        }

        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                ) {
                    videoSurface(Modifier.fillMaxSize())
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.52f))
                                .testTag("player_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Back",
                                tint = Color.White
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = AccentRed,
                            modifier = Modifier.weight(1f, fill = false)
                        ) {
                            Text(
                                text = "#${clip.rank} • ${HighlightRanker.gradeForScore(clip.finalScore)} (${clip.finalScore})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .widthIn(min = 160.dp, max = 230.dp)
                        .fillMaxHeight()
                        .background(Color(0xFF141414))
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = clip.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${PromptParser.formatSeconds(clip.startSeconds)} – ${PromptParser.formatSeconds(clip.endSeconds)} • ${com.example.core.render.FaceLayoutAnalyzer.displayLabelForMode(clip.layout)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                    if (isRendering || !renderMessage.isNullOrBlank()) {
                        val showBanner = isRendering || renderMessage?.contains("Rendered", ignoreCase = true) == true ||
                            renderMessage?.contains("warning", ignoreCase = true) == true ||
                            renderMessage?.contains("error", ignoreCase = true) == true ||
                            renderMessage?.contains("failed", ignoreCase = true) == true
                        if (showBanner && !renderMessage.isNullOrBlank()) {
                            Text(
                                text = renderMessage,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.tertiary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        renderRailButtons()
                    }
                }
            }
        } else {
            videoSurface(Modifier.fillMaxSize())

        // Top & bottom subtle gradient scrims so text and icons stay readable
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.65f), Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(170.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.80f))))
        )

        // Top-left back button + rank pill
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.45f))
                    .testTag("player_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White
                )
            }
            Surface(
                shape = CircleShape,
                color = AccentRed,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Text(
                    text = "#${clip.rank} • ${HighlightRanker.gradeForScore(clip.finalScore)} (${clip.finalScore})",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        // Live render progress badge at top-center/below back row
        if (isRendering || !renderMessage.isNullOrBlank()) {
            val showBanner = isRendering || renderMessage?.contains("Rendered", ignoreCase = true) == true ||
                renderMessage?.contains("warning", ignoreCase = true) == true ||
                renderMessage?.contains("error", ignoreCase = true) == true ||
                renderMessage?.contains("failed", ignoreCase = true) == true
            if (showBanner && !renderMessage.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.Black.copy(alpha = 0.72f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 14.dp, top = 62.dp, end = 78.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (isRendering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = AccentRed
                            )
                        }
                        Text(
                            text = renderMessage,
                            fontSize = 11.sp,
                            color = Color.White,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Bottom-left clip title & timing info
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 14.dp, bottom = 18.dp, end = 78.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = clip.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${PromptParser.formatSeconds(clip.startSeconds)} – ${PromptParser.formatSeconds(clip.endSeconds)} • ${com.example.core.render.FaceLayoutAnalyzer.displayLabelForMode(clip.layout)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.80f)
            )
            if (clip.reason.isNotBlank()) {
                Text(
                    text = clip.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Right-side vertical button column (all edit tools reachable via scroll)
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 6.dp, top = 10.dp, bottom = 10.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            renderRailButtons()
        }
        }
    }

    // Bottom sheet for the active edit tool
    val currentTool = activeTool
    if (currentTool != null) {
        ModalBottomSheet(
            onDismissRequest = { activeTool = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            PlayerToolSheetContent(
                tool = currentTool,
                clip = clip,
                options = editOptions,
                clipWords = clipWords,
                isRendering = isRendering,
                isFetchingBRoll = isFetchingBRoll,
                bRollStatus = bRollStatus,
                hasStockKeys = hasStockKeys,
                onOptionsChange = onEditOptionsChange,
                onApplyFrameToRun = onApplyFrameToRun,
                onFetchBRoll = onFetchBRoll,
                onReRender = { updated -> onReRender(clip, updated) },
                onClose = { activeTool = null }
            )
        }
    }
}

@Composable
private fun RailButton(
    icon: ImageVector,
    label: String,
    testTag: String,
    active: Boolean = false,
    tint: Color = Color.White,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .widthIn(min = 56.dp, max = 72.dp)
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .minimumInteractiveComponentSize()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .testTag(testTag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(
                    if (active) AccentRed
                    else Color.Black.copy(alpha = 0.52f)
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(19.dp)
            )
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium,
            color = Color.White,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}
