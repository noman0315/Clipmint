package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.media.TranscriptWord
import com.example.core.ranking.PromptParser
import com.example.core.render.MediaLibraryManager
import com.example.data.local.ClipEntity
import com.example.data.model.ClipEditOptions
import com.example.ui.theme.ClipMintCardShape
import com.example.ui.theme.ClipMintPillChip
import com.example.ui.theme.clipMintCardBorder
import com.example.ui.theme.clipMintCardColors
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import java.io.File
import java.io.FileOutputStream

private enum class EditorTab(val label: String) {
    TRIM("Trim"),
    AUTO("Auto-Edit"),
    FRAME("Frame"),
    TEXT("Text"),
    EXTRAS("Extras")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ClipEditorCard(
    clip: ClipEntity,
    options: ClipEditOptions,
    clipWords: List<TranscriptWord>,
    isRendering: Boolean,
    renderMessage: String?,
    isFetchingBRoll: Boolean,
    bRollStatus: String?,
    hasStockKeys: Boolean,
    onOptionsChange: (ClipEditOptions) -> Unit,
    onFetchBRoll: (query: String) -> Unit,
    onApplyAndRender: () -> Unit
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(EditorTab.TRIM) }
    var showCaptionEditor by remember { mutableStateOf(false) }
    var sfxTagChoice by remember { mutableStateOf("whoosh") }
    var musicTrackCount by remember { mutableIntStateOf(MediaLibraryManager.listMusicTracks(context).size) }
    var customSfxCount by remember { mutableIntStateOf(MediaLibraryManager.listCustomSfx(context).size) }
    var reactionLibCount by remember { mutableIntStateOf(MediaLibraryManager.listReactionImages(context).size) }

    val logoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = copyUriToLocalFile(context, uri, "logo_${clip.id}.png")
            if (saved != null) {
                onOptionsChange(options.copy(logoPath = saved.absolutePath))
                Toast.makeText(context, "Logo added.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val reactionPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = MediaLibraryManager.importReactionToLibrary(context, uri)
            if (saved != null) {
                reactionLibCount = MediaLibraryManager.listReactionImages(context).size
                onOptionsChange(options.copy(reactionImagePath = saved.absolutePath, reactionEmoji = ""))
                Toast.makeText(context, "Added to Reaction Library.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val musicPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = MediaLibraryManager.importAudioToLibrary(
                context, uri, MediaLibraryManager.musicDir(context), "track"
            )
            if (saved != null) {
                musicTrackCount = MediaLibraryManager.listMusicTracks(context).size
                onOptionsChange(options.copy(musicPath = saved.absolutePath))
                Toast.makeText(context, "Music track added to folder.", Toast.LENGTH_SHORT).show()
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
                onOptionsChange(options.copy(musicPath = all.first().absolutePath))
                Toast.makeText(context, "Imported $count track(s) into Music Folder.", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "No audio files found in that folder.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val sfxPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            val saved = MediaLibraryManager.importSfxToLibrary(context, uri, sfxTagChoice)
            if (saved != null) {
                customSfxCount = MediaLibraryManager.listCustomSfx(context).size
                onOptionsChange(options.copy(addSfx = true, useCustomSfxAuto = true))
                Toast.makeText(context, "Saved '$sfxTagChoice' SFX (auto-selected on render).", Toast.LENGTH_SHORT).show()
            }
        }
    }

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
            Text("Edit clip", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

            // Single-row swipeable pill tab chips optimized for mobile
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(EditorTab.entries.size) { index ->
                    val tab = EditorTab.entries[index]
                    val icon = when (tab) {
                        EditorTab.TRIM -> Icons.Filled.ContentCut
                        EditorTab.AUTO -> Icons.Filled.AutoFixHigh
                        EditorTab.FRAME -> Icons.Filled.Crop
                        EditorTab.TEXT -> Icons.Filled.TextFields
                        EditorTab.EXTRAS -> Icons.Filled.VideoLibrary
                    }
                    ClipMintPillChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text(tab.label) },
                        modifier = Modifier.testTag("editor_tab_${tab.name.lowercase()}")
                    )
                }
            }

            HorizontalDivider()

            when (activeTab) {
                EditorTab.TRIM -> {
                    val baseStart = clip.startSeconds.toFloat()
                    val baseEnd = clip.endSeconds.toFloat().coerceAtLeast(baseStart + 2f)
                    val curStart = (options.trimStartSeconds?.toFloat() ?: baseStart).coerceIn(baseStart, baseEnd - 1f)
                    val curEnd = (options.trimEndSeconds?.toFloat() ?: baseEnd).coerceIn(curStart + 1f, baseEnd)
                    val dur = (curEnd - curStart).coerceAtLeast(1f)

                    Text(
                        text = "Trim range: ${PromptParser.formatSeconds(curStart.toDouble())} – ${PromptParser.formatSeconds(curEnd.toDouble())} (${dur.toInt()}s)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    RangeSlider(
                        value = curStart..curEnd,
                        onValueChange = { range ->
                            onOptionsChange(
                                options.copy(
                                    trimStartSeconds = range.start.toDouble(),
                                    trimEndSeconds = range.endInclusive.toDouble()
                                )
                            )
                        },
                        valueRange = baseStart..baseEnd,
                        modifier = Modifier.testTag("trim_range_slider")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Start ${PromptParser.formatSeconds(baseStart.toDouble())}", style = MaterialTheme.typography.labelSmall)
                        TextButton(
                            onClick = {
                                onOptionsChange(options.copy(trimStartSeconds = null, trimEndSeconds = null))
                            }
                        ) {
                            Text("Reset trim")
                        }
                        Text("End ${PromptParser.formatSeconds(baseEnd.toDouble())}", style = MaterialTheme.typography.labelSmall)
                    }
                }

                EditorTab.AUTO -> {
                    EditSwitchRow(
                        title = "Cut pauses",
                        subtitle = "Removes dead air longer than 0.65s between words",
                        checked = options.cutPauses,
                        tag = "toggle_cut_pauses",
                        onCheckedChange = { onOptionsChange(options.copy(cutPauses = it)) }
                    )
                    EditSwitchRow(
                        title = "Cut fillers (um / uh)",
                        subtitle = "Drops filler sounds from the spoken track & captions",
                        checked = options.cutFillers,
                        tag = "toggle_cut_fillers",
                        onCheckedChange = { onOptionsChange(options.copy(cutFillers = it)) }
                    )
                    EditSwitchRow(
                        title = "Punch-in zooms (1.14×)",
                        subtitle = "Adds subtle retention zooms every ~7 seconds",
                        checked = options.punchIns,
                        tag = "toggle_punch_ins",
                        onCheckedChange = { onOptionsChange(options.copy(punchIns = it)) }
                    )
                    EditSwitchRow(
                        title = "Replay opener (2s hook)",
                        subtitle = "Teases the peak moment at the very start of the clip",
                        checked = options.replayOpener,
                        tag = "toggle_replay_opener",
                        onCheckedChange = { onOptionsChange(options.copy(replayOpener = it)) }
                    )
                    EditSwitchRow(
                        title = "Auto emoji captions",
                        subtitle = "Adds matching emojis on hype keywords (fire, money, shock...)",
                        checked = options.showEmojis,
                        tag = "toggle_emojis",
                        onCheckedChange = { onOptionsChange(options.copy(showEmojis = it)) }
                    )
                    EditSwitchRow(
                        title = "Sound effects (SFX)",
                        subtitle = "Synthesized whoosh, pop & ding hits synced to edits",
                        checked = options.addSfx,
                        tag = "toggle_sfx",
                        onCheckedChange = { onOptionsChange(options.copy(addSfx = it)) }
                    )
                }

                EditorTab.FRAME -> {
                    Text("Aspect ratio", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("9:16", "4:5", "1:1", "16:9").forEach { ar ->
                            ClipMintPillChip(
                                selected = options.aspectRatio == ar,
                                onClick = { onOptionsChange(options.copy(aspectRatio = ar)) },
                                label = { Text(ar) }
                            )
                        }
                    }

                    Text("Layout mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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
                                label = { Text(label) }
                            )
                        }
                    }

                    if (options.layoutMode == "grid") {
                        Text(
                            text = "Full grid is kept intact with blurred top & bottom fill. Face tracking and auto zoom are OFF.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (options.layoutMode == "reframe" || options.layoutMode == "facetrack") {
                        val activeProfile = com.example.core.render.ReframeProfile.fromId(options.reframeProfile)
                        Text("Single Speaker tracking style", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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
                    } else if (options.layoutMode == "stacked") {
                        Text("Webcam box position (horizontal: ${(options.webcamBoxLeft * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = options.webcamBoxLeft,
                            onValueChange = { onOptionsChange(options.copy(webcamBoxLeft = it)) },
                            valueRange = 0f..0.72f
                        )
                        Text("Webcam box position (vertical: ${(options.webcamBoxTop * 100).toInt()}%)", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = options.webcamBoxTop,
                            onValueChange = { onOptionsChange(options.copy(webcamBoxTop = it)) },
                            valueRange = 0f..0.72f
                        )
                    } else if (options.layoutMode == "center") {
                        Text("Horizontal crop pan: ${(options.frameCropX * 100).toInt()}%", style = MaterialTheme.typography.labelSmall)
                        Slider(
                            value = options.frameCropX,
                            onValueChange = { onOptionsChange(options.copy(frameCropX = it)) },
                            valueRange = 0f..1f
                        )
                    }
                }

                EditorTab.TEXT -> {
                    OutlinedTextField(
                        value = options.hookLine,
                        onValueChange = { onOptionsChange(options.copy(hookLine = it.take(60))) },
                        label = { Text("Hook line (first 2.6s)") },
                        placeholder = { Text("Wait for the ending...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("editor_hook_input")
                    )
                    OutlinedTextField(
                        value = options.persistentTitle,
                        onValueChange = { onOptionsChange(options.copy(persistentTitle = it.take(90))) },
                        label = { Text("Persistent top title (optional)") },
                        placeholder = { Text("Stays visible throughout the clip") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("editor_title_input")
                    )

                    Text("Caption style", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("bold", "punch", "clean", "comic", "off").forEach { preset ->
                            ClipMintPillChip(
                                selected = options.captionPreset == preset,
                                onClick = { onOptionsChange(options.copy(captionPreset = preset)) },
                                label = { Text(preset.replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }

                    Text("Caption font", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            ClipMintPillChip(
                                selected = options.captionFont.isBlank(),
                                onClick = { onOptionsChange(options.copy(captionFont = "")) },
                                label = { Text("Preset default") }
                            )
                        }
                        items(MediaLibraryManager.BUILT_IN_FONTS) { font ->
                            ClipMintPillChip(
                                selected = options.captionFont == font,
                                onClick = { onOptionsChange(options.copy(captionFont = font)) },
                                label = { Text(font) }
                            )
                        }
                    }

                    Text("Spoken word color (highlighted as creator speaks)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MediaLibraryManager.SPOKEN_WORD_COLORS) { (hex, label) ->
                            val selected = options.spokenWordColor.equals(hex, ignoreCase = true)
                            ColorSwatchChip(
                                hex = hex,
                                label = label,
                                selected = selected,
                                onClick = { onOptionsChange(options.copy(spokenWordColor = hex)) }
                            )
                        }
                    }

                    Text("Other words color", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(MediaLibraryManager.OTHER_WORD_COLORS) { (hex, label) ->
                            val selected = options.otherWordsColor.equals(hex, ignoreCase = true)
                            ColorSwatchChip(
                                hex = hex,
                                label = label,
                                selected = selected,
                                onClick = { onOptionsChange(options.copy(otherWordsColor = hex)) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Size", style = MaterialTheme.typography.labelMedium)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                listOf("s", "m", "l", "xl").forEach { sz ->
                                    ClipMintPillChip(
                                        selected = options.captionSize == sz,
                                        onClick = { onOptionsChange(options.copy(captionSize = sz)) },
                                        label = { Text(sz.uppercase()) }
                                    )
                                }
                            }
                        }
                    }

                    Text("Placement", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            ClipEditOptions.PLACEMENT_AUTO to "Auto",
                            ClipEditOptions.PLACEMENT_TOP to "Top",
                            ClipEditOptions.PLACEMENT_MIDDLE to "Middle",
                            ClipEditOptions.PLACEMENT_BOTTOM to "Bottom"
                        ).forEach { (pos, lbl) ->
                            ClipMintPillChip(
                                selected = kotlin.math.abs(options.captionPlacement - pos) < 0.08,
                                onClick = { onOptionsChange(options.copy(captionPlacement = pos)) },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("placement_${lbl.lowercase()}")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = { showCaptionEditor = true },
                        enabled = clipWords.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("editor_edit_words_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (options.wordOverrides.isEmpty()) "Edit caption words (${clipWords.size})"
                            else "Edit caption words (${options.wordOverrides.size} edited)"
                        )
                    }
                }

                EditorTab.EXTRAS -> {
                    // Music Folder + Low / Medium / High presets
                    Text(
                        "Music folder ($musicTrackCount track(s) saved)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { musicFolderPicker.launch(null) },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("editor_music_folder_button")
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Music folder")
                        }
                        OutlinedButton(
                            onClick = { musicPicker.launch(arrayOf("audio/*")) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Filled.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add track")
                        }
                        if (!options.musicPath.isNullOrBlank()) {
                            IconButton(onClick = { onOptionsChange(options.copy(musicPath = null)) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear track")
                            }
                        }
                    }
                    Text("Music volume level", style = MaterialTheme.typography.labelSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("low" to "Low (10%)", "medium" to "Medium (20%)", "high" to "High (35%)").forEach { (id, lbl) ->
                            ClipMintPillChip(
                                selected = options.musicLevel.equals(id, ignoreCase = true),
                                onClick = {
                                    onOptionsChange(
                                        options.copy(
                                            musicLevel = id,
                                            musicVolume = MediaLibraryManager.musicVolumeForLevel(id)
                                        )
                                    )
                                },
                                label = { Text(lbl) },
                                modifier = Modifier.testTag("music_level_$id")
                            )
                        }
                    }
                    EditSwitchRow(
                        title = "Auto-duck music under voice",
                        subtitle = "Lowers music automatically when the speaker talks",
                        checked = options.duckMusic,
                        tag = "toggle_duck_music",
                        onCheckedChange = { onOptionsChange(options.copy(duckMusic = it)) }
                    )

                    HorizontalDivider()

                    // Custom Sound Effects (SFX) auto-select library
                    Text(
                        "Sound effects library ($customSfxCount custom SFX)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Import your own SFX tagged by moment — ClipMint auto-selects them at punch-ins, openers & emoji hits.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    EditSwitchRow(
                        title = "Auto-select custom SFX",
                        subtitle = "Falls back to built-in synthesized SFX if folder is empty",
                        checked = options.useCustomSfxAuto,
                        tag = "toggle_custom_sfx_auto",
                        onCheckedChange = { onOptionsChange(options.copy(useCustomSfxAuto = it)) }
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf("whoosh", "pop", "ding", "boom", "laugh")) { tag ->
                            ClipMintPillChip(
                                selected = sfxTagChoice == tag,
                                onClick = { sfxTagChoice = tag },
                                label = { Text(tag.replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = { sfxPicker.launch(arrayOf("audio/*")) },
                        modifier = Modifier.fillMaxWidth().height(48.dp).testTag("editor_import_sfx_button")
                    ) {
                        Icon(Icons.Filled.MusicNote, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import custom '$sfxTagChoice' sound effect")
                    }

                    HorizontalDivider()

                    // Reaction Library
                    Text(
                        "Reaction library ($reactionLibCount custom images)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Adds a punchy sticker or emoji badge in the corner to amplify emotion & boost viewer retention.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(MediaLibraryManager.REACTION_PRESETS) { preset ->
                            ClipMintPillChip(
                                selected = options.reactionEmoji == preset.emoji && options.reactionImagePath.isNullOrBlank(),
                                onClick = {
                                    onOptionsChange(options.copy(reactionEmoji = preset.emoji, reactionImagePath = null))
                                },
                                label = { Text(if (preset.emoji.isEmpty()) preset.label else "${preset.emoji} ${preset.label}") }
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { reactionPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (options.reactionImagePath.isNullOrBlank()) "Add reaction image/GIF" else "Change reaction image")
                        }
                        if (!options.reactionImagePath.isNullOrBlank()) {
                            IconButton(onClick = { onOptionsChange(options.copy(reactionImagePath = null)) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove reaction image")
                            }
                        }
                    }

                    HorizontalDivider()

                    // Logo overlay
                    Text("Logo watermark", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedButton(
                            onClick = { logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (options.logoPath.isNullOrBlank()) "Pick logo" else "Change logo")
                        }
                        if (!options.logoPath.isNullOrBlank()) {
                            IconButton(onClick = { onOptionsChange(options.copy(logoPath = null)) }) {
                                Icon(Icons.Filled.Close, contentDescription = "Remove logo")
                            }
                        }
                    }
                    if (!options.logoPath.isNullOrBlank()) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("top_left" to "Top L", "top_right" to "Top R", "bottom_left" to "Bot L", "bottom_right" to "Bot R").forEach { (id, lbl) ->
                                ClipMintPillChip(
                                    selected = options.logoCorner == id,
                                    onClick = { onOptionsChange(options.copy(logoCorner = id)) },
                                    label = { Text(lbl) }
                                )
                            }
                        }
                    }

                    // Stock B-roll cutaway
                    Text("Stock B-roll cutaway (Pexels / Pixabay)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = options.bRollQuery,
                            onValueChange = { onOptionsChange(options.copy(bRollQuery = it.take(40))) },
                            placeholder = { Text("e.g. city night, cash, typing") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = { onFetchBRoll(options.bRollQuery) },
                            enabled = !isFetchingBRoll && options.bRollQuery.isNotBlank(),
                            modifier = Modifier.height(52.dp).testTag("editor_fetch_broll_button")
                        ) {
                            if (isFetchingBRoll) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Icon(Icons.Filled.Search, contentDescription = "Fetch B-roll")
                            }
                        }
                    }
                    if (!hasStockKeys) {
                        Text(
                            "Tip: Add a free Pexels or Pixabay API key in Settings to fetch real B-roll.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (!bRollStatus.isNullOrBlank()) {
                        Text(bRollStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (!options.bRollPath.isNullOrBlank()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("B-roll ready: ${File(options.bRollPath).name}", style = MaterialTheme.typography.labelSmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { onOptionsChange(options.copy(bRollPath = null)) }) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }

            Button(
                onClick = onApplyAndRender,
                enabled = !isRendering,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("player_rerender_button")
            ) {
                if (isRendering) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                } else {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(if (isRendering) (renderMessage ?: "Rendering...") else "Apply edits & re-render")
            }
        }
    }

    if (showCaptionEditor) {
        CaptionWordsDialog(
            words = clipWords,
            overrides = options.wordOverrides,
            onSave = { updated ->
                onOptionsChange(options.copy(wordOverrides = updated))
                showCaptionEditor = false
            },
            onDismiss = { showCaptionEditor = false }
        )
    }
}

@Composable
private fun EditSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag)
        )
    }
}

@Composable
private fun CaptionWordsDialog(
    words: List<TranscriptWord>,
    overrides: Map<Int, String>,
    onSave: (Map<Int, String>) -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf(overrides.toMutableMap()) }
    var revision by remember { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit caption words") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Fix spelling or clear a word to hide it when captions are burned.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(words.take(120)) { idx, w ->
                        val value = if (revision >= 0) draft[idx] ?: w.word else w.word
                        OutlinedTextField(
                            value = value,
                            onValueChange = { text ->
                                val next = draft.toMutableMap()
                                next[idx] = text
                                draft = next
                                revision++
                            },
                            label = { Text(PromptParser.formatSeconds(w.start)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(draft.filter { (idx, txt) -> words.getOrNull(idx)?.word != txt }) }) {
                Text("Save words")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun copyUriToLocalFile(context: android.content.Context, uri: Uri, fileName: String): File? {
    return try {
        val dir = File(context.filesDir, "editor_assets").apply { mkdirs() }
        val dest = File(dir, fileName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out, 64 * 1024) }
        } ?: return null
        dest
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun ColorSwatchChip(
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
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = RoundedCornerShape(20.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(swatchColor)
                .border(1.dp, Color.Black.copy(alpha = 0.25f), CircleShape)
        )
        Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
    }
}
