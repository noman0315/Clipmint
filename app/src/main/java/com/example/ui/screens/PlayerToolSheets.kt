package com.example.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.media.TranscriptWord
import com.example.core.ranking.PromptParser
import com.example.core.render.ClipThumbnailLoader
import com.example.core.render.MediaLibraryManager
import com.example.data.local.ClipEntity
import com.example.data.model.ClipEditOptions
import com.example.ui.theme.AccentRed
import com.example.ui.theme.ClipMintInputShape
import com.example.ui.theme.ClipMintPillChip
import com.example.ui.theme.clipMintCardBorder
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.roundToInt

enum class PlayerTool(val label: String) {
    TRIM("Trim"),
    CAPTIONS("Captions"),
    FRAME("Frame"),
    TEXT("Text"),
    ZOOM("Zoom"),
    REACT("React")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerToolSheetContent(
    tool: PlayerTool,
    clip: ClipEntity,
    options: ClipEditOptions,
    clipWords: List<TranscriptWord>,
    isRendering: Boolean,
    isFetchingBRoll: Boolean,
    bRollStatus: String?,
    hasStockKeys: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onApplyFrameToRun: (ClipEntity, ClipEditOptions, (String) -> Unit) -> Unit,
    onFetchBRoll: (String) -> Unit,
    onReRender: (ClipEditOptions) -> Unit,
    onClose: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
            .navigationBarsPadding()
            .imePadding()
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = tool.label,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Close sheet")
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        when (tool) {
            PlayerTool.TRIM -> TrimSheetBody(
                clip = clip,
                options = options,
                isRendering = isRendering,
                onOptionsChange = onOptionsChange,
                onApply = {
                    onReRender(options)
                    onClose()
                }
            )
            PlayerTool.CAPTIONS -> CaptionsSheetBody(
                options = options,
                clipWords = clipWords,
                isRendering = isRendering,
                onOptionsChange = onOptionsChange,
                onBurnAgain = {
                    onReRender(it)
                    onClose()
                }
            )
            PlayerTool.FRAME -> FrameSheetBody(
                clip = clip,
                options = options,
                isRendering = isRendering,
                onOptionsChange = onOptionsChange,
                onApplyFrameToRun = onApplyFrameToRun,
                onApply = {
                    onReRender(it)
                    onClose()
                }
            )
            PlayerTool.TEXT -> TextSheetBody(
                clip = clip,
                options = options,
                isRendering = isRendering,
                onOptionsChange = onOptionsChange,
                onApply = {
                    onReRender(it)
                    onClose()
                }
            )
            PlayerTool.ZOOM -> ZoomSheetBody(
                clip = clip,
                options = options,
                isRendering = isRendering,
                onOptionsChange = onOptionsChange,
                onApply = {
                    onReRender(it)
                    onClose()
                }
            )
            PlayerTool.REACT -> ReactSheetBody(
                clip = clip,
                options = options,
                isRendering = isRendering,
                isFetchingBRoll = isFetchingBRoll,
                bRollStatus = bRollStatus,
                hasStockKeys = hasStockKeys,
                onOptionsChange = onOptionsChange,
                onFetchBRoll = onFetchBRoll,
                onApply = {
                    onReRender(options)
                    onClose()
                }
            )
        }
    }
}

@Composable
private fun TrimSheetBody(
    clip: ClipEntity,
    options: ClipEditOptions,
    isRendering: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onApply: () -> Unit
) {
    val baseStart = clip.startSeconds.coerceAtLeast(0.0)
    val baseEnd = clip.endSeconds.coerceAtLeast(baseStart + 2.0)
    val minAllowedStart = (baseStart - 10.0).coerceAtLeast(0.0)
    val maxAllowedEnd = baseEnd + 10.0
    val curStart = (options.trimStartSeconds ?: baseStart).coerceIn(minAllowedStart, maxAllowedEnd - 1.0)
    val curEnd = (options.trimEndSeconds ?: baseEnd).coerceIn(curStart + 1.0, maxAllowedEnd)
    val dur = (curEnd - curStart).coerceAtLeast(1.0)

    Text(
        text = "${PromptParser.formatSeconds(curStart)} – ${PromptParser.formatSeconds(curEnd)} (${dur.toInt()}s)",
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.tertiary
    )

    // Start -1s / +1s buttons
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Start: ${PromptParser.formatSeconds(curStart)}", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val next = (curStart - 1.0).coerceIn(minAllowedStart, curEnd - 1.0)
                    onOptionsChange(options.copy(trimStartSeconds = next, trimEndSeconds = curEnd))
                },
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("trim_start_minus")
            ) { Text("-1s") }
            OutlinedButton(
                onClick = {
                    val next = (curStart + 1.0).coerceIn(minAllowedStart, curEnd - 1.0)
                    onOptionsChange(options.copy(trimStartSeconds = next, trimEndSeconds = curEnd))
                },
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("trim_start_plus")
            ) { Text("+1s") }
        }
    }

    // End -1s / +1s buttons
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("End: ${PromptParser.formatSeconds(curEnd)}", style = MaterialTheme.typography.bodyMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val next = (curEnd - 1.0).coerceIn(curStart + 1.0, maxAllowedEnd)
                    onOptionsChange(options.copy(trimStartSeconds = curStart, trimEndSeconds = next))
                },
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("trim_end_minus")
            ) { Text("-1s") }
            OutlinedButton(
                onClick = {
                    val next = (curEnd + 1.0).coerceIn(curStart + 1.0, maxAllowedEnd)
                    onOptionsChange(options.copy(trimStartSeconds = curStart, trimEndSeconds = next))
                },
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp).testTag("trim_end_plus")
            ) { Text("+1s") }
        }
    }

    RangeSlider(
        value = curStart.toFloat()..curEnd.toFloat(),
        onValueChange = { r ->
            onOptionsChange(
                options.copy(
                    trimStartSeconds = r.start.toDouble(),
                    trimEndSeconds = r.endInclusive.toDouble()
                )
            )
        },
        valueRange = minAllowedStart.toFloat()..maxAllowedEnd.toFloat(),
        modifier = Modifier.testTag("sheet_trim_slider")
    )

    SheetSwitchRow(
        title = "Remove audio",
        subtitle = "Outputs this clip completely muted (no voice, music, or SFX)",
        checked = options.removeAudio,
        testTag = "sheet_trim_remove_audio",
        onCheckedChange = { onOptionsChange(options.copy(removeAudio = it)) }
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = {
                onOptionsChange(options.copy(trimStartSeconds = null, trimEndSeconds = null, removeAudio = false))
            },
            shape = CircleShape,
            border = clipMintCardBorder(),
            modifier = Modifier.heightIn(min = 48.dp)
        ) {
            Text("Reset")
        }
        Button(
            onClick = onApply,
            enabled = !isRendering,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("trim_apply_recut_button")
        ) {
            if (isRendering) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                Spacer(Modifier.width(6.dp))
            }
            Text("Apply and re-cut", fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaptionsSheetBody(
    options: ClipEditOptions,
    clipWords: List<TranscriptWord>,
    isRendering: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onBurnAgain: (ClipEditOptions) -> Unit
) {
    var draftWords by remember(options.wordOverrides) {
        mutableStateOf(options.wordOverrides.toMutableMap())
    }
    var rev by remember { mutableIntStateOf(0) }

    Text("Caption style", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("bold", "punch", "clean", "comic", "off").forEach { preset ->
            ClipMintPillChip(
                selected = options.captionPreset == preset,
                onClick = { onOptionsChange(options.copy(captionPreset = preset)) },
                label = { Text(preset.replaceFirstChar { it.uppercase() }) }
            )
        }
    }

    Text("Font", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        ClipMintPillChip(
            selected = options.captionFont.isBlank(),
            onClick = { onOptionsChange(options.copy(captionFont = "")) },
            label = { Text("Preset default") }
        )
        MediaLibraryManager.BUILT_IN_FONTS.forEach { font ->
            ClipMintPillChip(
                selected = options.captionFont == font,
                onClick = { onOptionsChange(options.copy(captionFont = font)) },
                label = { Text(font) }
            )
        }
    }

    Text("Spoken word color", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MediaLibraryManager.SPOKEN_WORD_COLORS.forEach { (hex, label) ->
            SheetColorChip(hex, label, options.spokenWordColor.equals(hex, true)) {
                onOptionsChange(options.copy(spokenWordColor = hex))
            }
        }
    }

    Text("Other words color", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        MediaLibraryManager.OTHER_WORD_COLORS.forEach { (hex, label) ->
            SheetColorChip(hex, label, options.otherWordsColor.equals(hex, true)) {
                onOptionsChange(options.copy(otherWordsColor = hex))
            }
        }
    }

    Text("Size", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("s", "m", "l", "xl").forEach { sz ->
            ClipMintPillChip(
                selected = options.captionSize == sz,
                onClick = { onOptionsChange(options.copy(captionSize = sz)) },
                label = { Text(sz.uppercase()) }
            )
        }
    }

    Text("Position", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            ClipEditOptions.PLACEMENT_AUTO to "Auto",
            ClipEditOptions.PLACEMENT_TOP to "Top",
            ClipEditOptions.PLACEMENT_MIDDLE to "Middle",
            ClipEditOptions.PLACEMENT_BOTTOM to "Bottom"
        ).forEach { (pos, lbl) ->
            ClipMintPillChip(
                selected = abs(options.captionPlacement - pos) < 0.08,
                onClick = { onOptionsChange(options.copy(captionPlacement = pos)) },
                label = { Text(lbl) }
            )
        }
    }

    if (clipWords.isNotEmpty()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text(
            text = "Fix words (${clipWords.size.coerceAtMost(120)} words — clear to hide)",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            clipWords.take(120).forEachIndexed { idx, word ->
                val text = if (rev >= 0) draftWords[idx] ?: word.word else word.word
                OutlinedTextField(
                    value = text,
                    onValueChange = { updated ->
                        val next = draftWords.toMutableMap()
                        next[idx] = updated
                        draftWords = next
                        rev++
                        val cleaned = next.filter { (i, t) -> clipWords.getOrNull(i)?.word != t }
                        onOptionsChange(options.copy(wordOverrides = cleaned))
                    },
                    label = { Text(PromptParser.formatSeconds(word.start)) },
                    singleLine = true,
                    shape = ClipMintInputShape,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    } else {
        Text(
            text = "No transcript words found for this clip.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = {
                draftWords = mutableMapOf()
                rev++
                onOptionsChange(
                    options.copy(
                        captionPreset = "bold",
                        captionFont = "",
                        spokenWordColor = "",
                        otherWordsColor = "",
                        captionSize = "m",
                        captionPlacement = ClipEditOptions.PLACEMENT_BOTTOM,
                        wordOverrides = emptyMap()
                    )
                )
            },
            shape = CircleShape,
            border = clipMintCardBorder(),
            modifier = Modifier.heightIn(min = 48.dp).testTag("captions_reset_button")
        ) {
            Text("Reset")
        }
        Button(
            onClick = {
                val cleaned = draftWords.filter { (i, t) -> clipWords.getOrNull(i)?.word != t }
                val updated = options.copy(wordOverrides = cleaned)
                onOptionsChange(updated)
                onBurnAgain(updated)
            },
            enabled = !isRendering,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("captions_burn_again_button")
        ) {
            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("Burn in again", fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrameSheetBody(
    clip: ClipEntity,
    options: ClipEditOptions,
    isRendering: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onApplyFrameToRun: (ClipEntity, ClipEditOptions, (String) -> Unit) -> Unit,
    onApply: (ClipEditOptions) -> Unit
) {
    val context = LocalContext.current
    var frameBmp by remember(clip.id, clip.filePath) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(clip.id, clip.filePath) {
        frameBmp = ClipThumbnailLoader.loadThumbnail(context, clip)
    }

    Text("Aspect ratio", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("9:16", "4:5", "1:1", "16:9").forEach { ar ->
            ClipMintPillChip(
                selected = options.aspectRatio == ar,
                onClick = { onOptionsChange(options.copy(aspectRatio = ar)) },
                label = { Text(ar) }
            )
        }
    }

    val detectedLabel = com.example.core.render.FaceLayoutAnalyzer.displayLabelForMode(clip.layout)
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth().testTag("frame_detected_layout_badge")
    ) {
        Text(
            text = "Detected layout: $detectedLabel",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
        )
    }

    Text("Layout mode", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(
            "auto" to "Auto",
            "stacked" to "Gameplay + Facecam",
            "grid" to "Grid",
            "reframe" to "Single Speaker",
            "center" to "Gameplay Only"
        ).forEach { (id, label) ->
            val isSelected = options.layoutMode == id || (id == "reframe" && options.layoutMode == "facetrack")
            ClipMintPillChip(
                selected = isSelected,
                onClick = { onOptionsChange(options.copy(layoutMode = id)) },
                label = { Text(label) },
                modifier = Modifier.testTag("frame_layout_$id")
            )
        }
    }

    val isGrid = options.layoutMode == "grid"
    val isReframe = options.layoutMode == "reframe" || options.layoutMode == "facetrack"
    if (isReframe) {
        val activeProfile = com.example.core.render.ReframeProfile.fromId(options.reframeProfile)
        Text("Single Speaker tracking style", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            com.example.core.render.ReframeProfile.entries.forEach { profile ->
                ClipMintPillChip(
                    selected = activeProfile == profile,
                    onClick = { onOptionsChange(options.copy(layoutMode = "reframe", reframeProfile = profile.id)) },
                    label = { Text(profile.label) }
                )
            }
        }
        Text(
            text = "${activeProfile.description} Zoom only triggers on loud spikes or laughter.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    val isStacked = options.layoutMode == "stacked"
    Text(
        text = when {
            isGrid -> "Full video-call grid stays intact inside 9:16 with blurred top & bottom fill. Face tracking and zoom are disabled."
            isStacked -> "Drag the red webcam box to move it. Drag the bottom-right corner handle to resize it. Crop stays locked for the whole clip."
            isReframe -> "Smooth Single Speaker tracking follows the speaker gently with no sudden jumps. Re-render to apply."
            else -> "Drag left or right on the picture to choose the horizontal framing."
        },
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    // Interactive finger-drag frame / webcam box canvas
    var boxLeft by remember(options.webcamBoxLeft) { mutableFloatStateOf(options.webcamBoxLeft.coerceIn(0f, 0.88f)) }
    var boxTop by remember(options.webcamBoxTop) { mutableFloatStateOf(options.webcamBoxTop.coerceIn(0f, 0.88f)) }
    var boxW by remember(options.webcamBoxWidth) { mutableFloatStateOf(options.webcamBoxWidth.coerceIn(0.12f, 0.90f)) }
    var boxH by remember(options.webcamBoxHeight) { mutableFloatStateOf(options.webcamBoxHeight.coerceIn(0.12f, 0.90f)) }
    var cropX by remember(options.frameCropX) { mutableFloatStateOf(options.frameCropX.coerceIn(0f, 1f)) }
    val latestOptions by rememberUpdatedState(options)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF101010))
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
            .then(
                if (!isStacked && !isGrid) {
                    Modifier.pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val delta = dragAmount.x / size.width.toFloat().coerceAtLeast(1f)
                            cropX = (cropX + delta).coerceIn(0f, 1f)
                            onOptionsChange(latestOptions.copy(frameCropX = cropX))
                        }
                    }
                } else Modifier
            )
    ) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        val bmp = frameBmp
        if (bmp != null && !bmp.isRecycled) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Clip frame preview",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Source frame preview", style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.6f))
            }
        }

        if (isStacked) {
            // Draggable & resizable webcam box
            val safeW = boxW.coerceIn(0.12f, 0.90f)
            val safeH = boxH.coerceIn(0.12f, 0.90f)
            val safeL = boxLeft.coerceIn(0f, (1f - safeW).coerceAtLeast(0f))
            val safeT = boxTop.coerceIn(0f, (1f - safeH).coerceAtLeast(0f))

            Box(
                modifier = Modifier
                    .offset {
                        IntOffset((safeL * wPx).roundToInt(), (safeT * hPx).roundToInt())
                    }
                    .size(
                        width = with(density) { (safeW * wPx).toDp() },
                        height = with(density) { (safeH * hPx).toDp() }
                    )
                    .background(AccentRed.copy(alpha = 0.18f), RoundedCornerShape(6.dp))
                    .border(2.dp, AccentRed, RoundedCornerShape(6.dp))
                    .pointerInput(Unit) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val nL = (boxLeft + dragAmount.x / wPx).coerceIn(0f, (1f - boxW).coerceAtLeast(0f))
                            val nT = (boxTop + dragAmount.y / hPx).coerceIn(0f, (1f - boxH).coerceAtLeast(0f))
                            boxLeft = nL
                            boxTop = nT
                            onOptionsChange(
                                latestOptions.copy(
                                    webcamBoxLeft = nL,
                                    webcamBoxTop = nT,
                                    webcamBoxWidth = boxW,
                                    webcamBoxHeight = boxH
                                )
                            )
                        }
                    }
            ) {
                Text(
                    text = "CAM",
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .background(AccentRed, RoundedCornerShape(bottomEnd = 4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                )
                // Resize handle (bottom-right)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(32.dp)
                        .clip(RoundedCornerShape(topStart = 8.dp))
                        .background(AccentRed)
                        .pointerInput(Unit) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val nW = (boxW + dragAmount.x / wPx).coerceIn(0.12f, (1f - boxLeft).coerceAtLeast(0.12f))
                                val nH = (boxH + dragAmount.y / hPx).coerceIn(0.12f, (1f - boxTop).coerceAtLeast(0.12f))
                                boxW = nW
                                boxH = nH
                                onOptionsChange(
                                    latestOptions.copy(
                                        webcamBoxLeft = boxLeft,
                                        webcamBoxTop = boxTop,
                                        webcamBoxWidth = nW,
                                        webcamBoxHeight = nH
                                    )
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.OpenWith,
                        contentDescription = "Resize webcam box",
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else if (isGrid) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .border(2.dp, AccentRed.copy(alpha = 0.7f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.BottomCenter
            ) {
                Text(
                    text = "Full grid kept intact (blur fill top & bottom)",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
        } else {
            // Draggable horizontal crop window indicator
            val guideFraction = when (options.aspectRatio) {
                "1:1" -> 0.56f
                "4:5" -> 0.45f
                "16:9" -> 0.96f
                else -> 0.34f
            }
            val guideLeft = (cropX * (1f - guideFraction)).coerceIn(0f, 1f - guideFraction)
            Box(
                modifier = Modifier
                    .offset { IntOffset((guideLeft * wPx).roundToInt(), 0) }
                    .fillMaxHeight()
                    .width(with(density) { (guideFraction * wPx).toDp() })
                    .background(AccentRed.copy(alpha = 0.14f))
                    .border(2.dp, AccentRed)
            )
        }
    }

    Text(
        text = when {
            isGrid -> "Side cropping, face tracking, and auto zoom are OFF."
            isStacked -> "Box: X ${(boxLeft * 100).toInt()}% • Y ${(boxTop * 100).toInt()}% • W ${(boxW * 100).toInt()}% • H ${(boxH * 100).toInt()}%"
            else -> "Horizontal pan: ${(cropX * 100).toInt()}%"
        },
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    FilledTonalButton(
        onClick = {
            onApplyFrameToRun(clip, options) { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        },
        shape = CircleShape,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("frame_use_all_run_button")
    ) {
        Text("Use for all clips in this run", fontWeight = FontWeight.SemiBold)
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        OutlinedButton(
            onClick = {
                val reset = options.copy(
                    layoutMode = "auto",
                    frameCropX = 0.5f,
                    webcamBoxLeft = 0.68f,
                    webcamBoxTop = 0.02f,
                    webcamBoxWidth = 0.28f,
                    webcamBoxHeight = 0.28f
                )
                onOptionsChange(reset)
            },
            shape = CircleShape,
            border = clipMintCardBorder(),
            modifier = Modifier.heightIn(min = 48.dp).testTag("frame_back_to_auto_button")
        ) {
            Text("Back to auto")
        }
        Button(
            onClick = { onApply(options) },
            enabled = !isRendering,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("frame_apply_button")
        ) {
            Text("Apply & re-render", fontWeight = FontWeight.Bold)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextSheetBody(
    clip: ClipEntity,
    options: ClipEditOptions,
    isRendering: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onApply: (ClipEditOptions) -> Unit
) {
    val currentMode = when {
        options.showPersistentTitle -> "title"
        options.showHookLine -> "hook"
        else -> "none"
    }

    Text("Top headline", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("hook" to "Hook line", "title" to "Full title", "none" to "None").forEach { (id, label) ->
            ClipMintPillChip(
                selected = currentMode == id,
                onClick = {
                    onOptionsChange(
                        options.copy(
                            showHookLine = id == "hook",
                            showPersistentTitle = id == "title"
                        )
                    )
                },
                label = { Text(label) },
                modifier = Modifier.testTag("text_mode_$id")
            )
        }
    }

    if (currentMode == "hook") {
        OutlinedTextField(
            value = options.hookLine,
            onValueChange = { onOptionsChange(options.copy(hookLine = it.take(60))) },
            label = { Text("Hook line (first 2.6s)") },
            placeholder = { Text(clip.title.take(60)) },
            singleLine = true,
            shape = ClipMintInputShape,
            modifier = Modifier.fillMaxWidth()
        )
    } else if (currentMode == "title") {
        OutlinedTextField(
            value = options.persistentTitle,
            onValueChange = { onOptionsChange(options.copy(persistentTitle = it.take(90))) },
            label = { Text("Full title (stays on top)") },
            placeholder = { Text(clip.title.take(90)) },
            singleLine = true,
            shape = ClipMintInputShape,
            modifier = Modifier.fillMaxWidth()
        )
    }

    OutlinedTextField(
        value = options.customTextOverlay,
        onValueChange = { onOptionsChange(options.copy(customTextOverlay = it.take(100))) },
        label = { Text("My own text overlay (optional)") },
        placeholder = { Text("e.g. Follow for part 2!") },
        singleLine = true,
        shape = ClipMintInputShape,
        modifier = Modifier.fillMaxWidth().testTag("text_custom_overlay_input")
    )

    Button(
        onClick = { onApply(options) },
        enabled = !isRendering,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("text_apply_button")
    ) {
        Text("Apply & re-render", fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ZoomSheetBody(
    clip: ClipEntity,
    options: ClipEditOptions,
    isRendering: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onApply: (ClipEditOptions) -> Unit
) {
    val clipLen = (clip.endSeconds - clip.startSeconds).coerceAtLeast(2.0)
    var pickSec by rememberSaveable(clip.id) {
        mutableFloatStateOf((clipLen * 0.35).toFloat().coerceIn(0f, clipLen.toFloat()))
    }
    val safePickSec = pickSec.coerceIn(0f, clipLen.toFloat())

    SheetSwitchRow(
        title = "Auto punch-ins on emphasised lines",
        subtitle = "Subtle 1.14× retention zooms automatically",
        checked = options.punchIns,
        testTag = "zoom_auto_switch",
        onCheckedChange = { onOptionsChange(options.copy(punchIns = it)) }
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

    Text(
        text = "Add zoom at ${PromptParser.formatSeconds(safePickSec.toDouble())} (lasts 2.2s)",
        style = MaterialTheme.typography.bodyMedium,
        fontWeight = FontWeight.SemiBold
    )
    Slider(
        value = safePickSec,
        onValueChange = { pickSec = it },
        valueRange = 0f..clipLen.toFloat(),
        modifier = Modifier.testTag("zoom_time_slider")
    )
    OutlinedButton(
        onClick = {
            val rounded = ((safePickSec * 2f).roundToInt() / 2.0).coerceIn(0.0, clipLen)
            if (options.customZoomTimes.none { abs(it - rounded) < 0.8 }) {
                onOptionsChange(options.copy(customZoomTimes = (options.customZoomTimes + rounded).sorted()))
            }
        },
        shape = CircleShape,
        border = clipMintCardBorder(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("zoom_add_button")
    ) {
        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Add zoom at ${PromptParser.formatSeconds(safePickSec.toDouble())}")
    }

    if (options.customZoomTimes.isNotEmpty()) {
        Text("Chosen zooms (${options.customZoomTimes.size})", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            options.customZoomTimes.forEach { sec ->
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = clipMintCardBorder(),
                    onClick = {
                        onOptionsChange(options.copy(customZoomTimes = options.customZoomTimes.filterNot { it == sec }))
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(PromptParser.formatSeconds(sec), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                        Icon(Icons.Filled.Close, contentDescription = "Remove zoom at ${PromptParser.formatSeconds(sec)}", modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    } else {
        Text(
            text = "No manual zooms added yet.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    Button(
        onClick = { onApply(options) },
        enabled = !isRendering,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("zoom_apply_button")
    ) {
        Text("Apply & re-render", fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReactSheetBody(
    clip: ClipEntity,
    options: ClipEditOptions,
    isRendering: Boolean,
    isFetchingBRoll: Boolean,
    bRollStatus: String?,
    hasStockKeys: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onFetchBRoll: (String) -> Unit,
    onApply: () -> Unit
) {
    val context = LocalContext.current
    var musicTrackCount by remember { mutableIntStateOf(MediaLibraryManager.listMusicTracks(context).size) }

    val reactionPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = MediaLibraryManager.importReactionToLibrary(context, uri)
            if (saved != null) {
                onOptionsChange(options.copy(reactionOnBigMoment = true, reactionImagePath = saved.absolutePath, reactionEmoji = ""))
                Toast.makeText(context, "Reaction image saved.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val musicFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri != null) {
            val count = MediaLibraryManager.importMusicFolder(context, treeUri)
            val all = MediaLibraryManager.listMusicTracks(context)
            musicTrackCount = all.size
            if (count > 0 && all.isNotEmpty()) {
                onOptionsChange(
                    options.copy(
                        musicPath = all.first().absolutePath,
                        musicLevel = if (options.musicLevel == "off") "medium" else options.musicLevel,
                        musicVolume = MediaLibraryManager.musicVolumeForLevel(if (options.musicLevel == "off") "medium" else options.musicLevel)
                    )
                )
            }
        }
    }

    SheetSwitchRow(
        title = "Reaction on big moment",
        subtitle = "Shows emoji or sticker badge on the clip's peak",
        checked = options.reactionOnBigMoment,
        testTag = "react_big_moment_switch",
        onCheckedChange = {
            onOptionsChange(
                options.copy(
                    reactionOnBigMoment = it,
                    reactionEmoji = if (it && options.reactionEmoji.isBlank() && options.reactionImagePath.isNullOrBlank()) "🔥" else options.reactionEmoji
                )
            )
        }
    )

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        MediaLibraryManager.REACTION_PRESETS.filter { it.emoji.isNotEmpty() }.forEach { preset ->
            ClipMintPillChip(
                selected = options.reactionEmoji == preset.emoji && options.reactionImagePath.isNullOrBlank(),
                onClick = {
                    onOptionsChange(
                        options.copy(
                            reactionOnBigMoment = true,
                            reactionEmoji = preset.emoji,
                            reactionImagePath = null
                        )
                    )
                },
                label = { Text("${preset.emoji} ${preset.label}") }
            )
        }
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(
            onClick = { reactionPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            shape = CircleShape,
            border = clipMintCardBorder(),
            modifier = Modifier.weight(1f).heightIn(min = 48.dp)
        ) {
            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (options.reactionImagePath.isNullOrBlank()) "Add image / GIF" else "Change image")
        }
        if (!options.reactionImagePath.isNullOrBlank()) {
            IconButton(onClick = { onOptionsChange(options.copy(reactionImagePath = null)) }) {
                Icon(Icons.Filled.Close, contentDescription = "Remove reaction image")
            }
        }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

    Text("Music ($musicTrackCount track(s) in folder)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("off" to "Off", "low" to "Low", "medium" to "Medium", "high" to "High").forEach { (id, lbl) ->
            ClipMintPillChip(
                selected = options.musicLevel.equals(id, true),
                onClick = {
                    onOptionsChange(
                        options.copy(
                            musicLevel = id,
                            musicVolume = MediaLibraryManager.musicVolumeForLevel(id)
                        )
                    )
                },
                label = { Text(lbl) }
            )
        }
    }
    OutlinedButton(
        onClick = { musicFolderPicker.launch(null) },
        shape = CircleShape,
        border = clipMintCardBorder(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
    ) {
        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(6.dp))
        Text("Pick music folder")
    }

    SheetSwitchRow(
        title = "Sound effects (SFX)",
        subtitle = "Whoosh, pop & ding cues on edits",
        checked = options.addSfx,
        testTag = "react_sfx_switch",
        onCheckedChange = { onOptionsChange(options.copy(addSfx = it, useCustomSfxAuto = it)) }
    )

    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

    Text("Voices louder than the game", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("off" to "Off", "little" to "A little", "lot" to "A lot").forEach { (id, lbl) ->
            ClipMintPillChip(
                selected = options.voiceBoostLevel.equals(id, true),
                onClick = { onOptionsChange(options.copy(voiceBoostLevel = id)) },
                label = { Text(lbl) },
                modifier = Modifier.testTag("react_voice_boost_$id")
            )
        }
    }

    if (!options.isStreamContent && options.layoutMode != "stacked") {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        Text("Stock B-roll cutaway", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = options.bRollQuery,
                onValueChange = { onOptionsChange(options.copy(bRollQuery = it.take(40))) },
                placeholder = { Text("e.g. city night") },
                singleLine = true,
                shape = ClipMintInputShape,
                modifier = Modifier.weight(1f)
            )
            OutlinedButton(
                onClick = { onFetchBRoll(options.bRollQuery) },
                enabled = !isFetchingBRoll && options.bRollQuery.isNotBlank() && hasStockKeys,
                shape = CircleShape,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                if (isFetchingBRoll) CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                else Icon(Icons.Filled.Search, contentDescription = "Fetch B-roll")
            }
        }
        if (!bRollStatus.isNullOrBlank()) {
            Text(bRollStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
        }
    }

    Button(
        onClick = onApply,
        enabled = !isRendering,
        shape = CircleShape,
        colors = ButtonDefaults.buttonColors(containerColor = AccentRed, contentColor = Color.White),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("react_apply_button")
    ) {
        Text("Apply & re-render", fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SheetSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentRed
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun SheetColorChip(
    hex: String,
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val swatchColor = remember(hex) {
        try {
            Color(android.graphics.Color.parseColor("#$hex"))
        } catch (_: Exception) {
            Color.White
        }
    }
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) Color.White else MaterialTheme.colorScheme.surfaceVariant,
        border = clipMintCardBorder(),
        modifier = Modifier.heightIn(min = 40.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
            )
        }
    }
}
