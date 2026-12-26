package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.MovieCreation
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.render.BatchZipExporter
import com.example.core.render.BatchZipResult
import com.example.core.render.ThermalLevel
import com.example.core.render.ThermalSnapshot
import com.example.data.local.ClipEntity
import com.example.data.local.ClipRunEntity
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class ClipSortMode(val label: String) {
    RANKED("Ranked"),
    HOOK("Strongest hook"),
    ENERGY("Most energy"),
    SHORTEST("Shortest first")
}

private enum class ClipDateFilter(val label: String) {
    ANY_TIME("Any time"),
    TODAY("Today"),
    THIS_WEEK("This week"),
    THIS_MONTH("This month")
}

private data class RunClipGroup(
    val runId: Long,
    val title: String,
    val createdAtMillis: Long,
    val clips: List<ClipEntity>,
    val renderedClips: List<ClipEntity>
)

private fun startOfDayMillis(): Long {
    return Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun formatRunDate(millis: Long): String {
    if (millis <= 0L) return ""
    return SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(millis))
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
    onBoostClip: (ClipEntity) -> Unit,
    onSaveToGallery: (ClipEntity, (String) -> Unit) -> Unit,
    onDeleteClip: (ClipEntity) -> Unit,
    onRenderAllPending: () -> Unit = {},
    batchZipInProgress: Boolean = false,
    batchZipMessage: String? = null,
    lastBatchZipFile: File? = null,
    lastBatchZipResult: BatchZipResult? = null,
    onDownloadAllZip: (List<ClipEntity>) -> Unit = {},
    onSaveZipToUri: (File, Uri) -> Unit = { _, _ -> },
    runs: List<ClipRunEntity> = emptyList(),
    onDeleteRun: (Long) -> Unit = {},
    thermalSnapshot: ThermalSnapshot = ThermalSnapshot()
) {
    val context = LocalContext.current
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var dateFilter by rememberSaveable { mutableStateOf(ClipDateFilter.ANY_TIME) }
    var sortMode by rememberSaveable { mutableStateOf(ClipSortMode.RANKED) }
    var pendingDeleteRun by remember { mutableStateOf<RunClipGroup?>(null) }
    var dismissedZipName by rememberSaveable { mutableStateOf<String?>(null) }
    val saveZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        val file = lastBatchZipFile
        if (uri != null && file != null && file.exists()) {
            onSaveZipToUri(file, uri)
        }
    }

    val runsById = remember(runs) { runs.associateBy { it.id } }

    val groupedRuns = remember(clips, runsById, searchQuery, dateFilter, sortMode) {
        val now = System.currentTimeMillis()
        val cutoffMillis = when (dateFilter) {
            ClipDateFilter.ANY_TIME -> 0L
            ClipDateFilter.TODAY -> startOfDayMillis()
            ClipDateFilter.THIS_WEEK -> now - 7L * 24L * 60L * 60L * 1000L
            ClipDateFilter.THIS_MONTH -> now - 30L * 24L * 60L * 60L * 1000L
        }
        val q = searchQuery.trim().lowercase()

        val filteredClips = clips.filter { clip ->
            val run = runsById[clip.runId]
            val itemDate = run?.createdAtMillis ?: clip.createdAtMillis
            val matchesDate = itemDate >= cutoffMillis
            val matchesQuery = if (q.isEmpty()) true else {
                clip.title.lowercase().contains(q) ||
                    clip.reason.lowercase().contains(q) ||
                    (run?.title?.lowercase()?.contains(q) == true)
            }
            matchesDate && matchesQuery
        }

        val sortedClips: (List<ClipEntity>) -> List<ClipEntity> = { list ->
            when (sortMode) {
                ClipSortMode.RANKED -> list.sortedWith(compareByDescending<ClipEntity> { it.finalScore }.thenBy { it.rank })
                ClipSortMode.HOOK -> list.sortedWith(compareByDescending<ClipEntity> { it.hookScore }.thenByDescending { it.finalScore })
                ClipSortMode.ENERGY -> list.sortedWith(compareByDescending<ClipEntity> { it.energyScore }.thenByDescending { it.finalScore })
                ClipSortMode.SHORTEST -> list.sortedWith(compareBy<ClipEntity> { it.endSeconds - it.startSeconds }.thenByDescending { it.finalScore })
            }
        }

        filteredClips
            .groupBy { it.runId }
            .map { (runId, runClips) ->
                val run = runsById[runId]
                val ordered = sortedClips(runClips)
                val rendered = ordered.filter {
                    it.filePath.isNotBlank() && File(it.filePath).let { f -> f.exists() && f.length() > 0L }
                }.sortedBy { it.rank }
                RunClipGroup(
                    runId = runId,
                    title = run?.title?.takeIf { it.isNotBlank() } ?: "Run #$runId",
                    createdAtMillis = run?.createdAtMillis ?: runClips.maxOfOrNull { it.createdAtMillis } ?: 0L,
                    clips = ordered,
                    renderedClips = rendered
                )
            }
            .sortedByDescending { it.createdAtMillis }
    }

    val totalMatchedClips = remember(groupedRuns) { groupedRuns.sumOf { it.clips.size } }
    val pendingCount = remember(clips) {
        clips.count { it.filePath.isBlank() || !File(it.filePath).exists() }
    }
    val allRenderedClips = remember(clips) {
        clips.filter { it.filePath.isNotBlank() && File(it.filePath).let { f -> f.exists() && f.length() > 0L } }
            .sortedWith(compareByDescending<ClipEntity> { it.createdAtMillis }.thenBy { it.rank })
    }

    val activeZipDialog = lastBatchZipResult?.takeIf {
        !batchZipInProgress && it.shareableZipFile.exists() && it.fileName != dismissedZipName
    }
    activeZipDialog?.let { info ->
        AlertDialog(
            onDismissRequest = { dismissedZipName = info.fileName },
            title = { Text("ZIP ready") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Packed ${info.clipCount} clip(s) + matching .txt files and ${BatchZipExporter.COMBINED_METADATA_FILE} with title, description & hashtags (${BatchZipExporter.formatSizeMb(info.totalBytes)})."
                    )
                    Text(
                        text = if (info.savedToDownloads) "Saved to: ${info.savedDisplayPath}"
                        else "Saved in app folder: ${info.savedDisplayPath}\nTap \"Save to folder\" below to copy it to Downloads or any folder.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        saveZipLauncher.launch(info.fileName)
                    },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("zip_ready_save_button")
                ) {
                    Icon(Icons.Filled.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save to folder")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = {
                            runCatching {
                                val intent = BatchZipExporter.buildZipShareIntent(
                                    context = context,
                                    zipFile = info.shareableZipFile,
                                    title = "ClipMint batch (${info.clipCount} clips)"
                                )
                                context.startActivity(
                                    android.content.Intent.createChooser(intent, "Share clips ZIP")
                                )
                            }.onFailure {
                                Toast.makeText(context, "Could not share ZIP.", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("zip_ready_share_button")
                    ) {
                        Text("Share")
                    }
                    TextButton(
                        onClick = { dismissedZipName = info.fileName },
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Done")
                    }
                }
            }
        )
    }

    pendingDeleteRun?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRun = null },
            title = { Text("Delete run?") },
            text = {
                Box(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "This will permanently delete \"${target.title}\" and all ${target.clips.size} clip(s) from this run."
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRun(target.runId)
                        pendingDeleteRun = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StatusErr,
                        contentColor = Color.White
                    ),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("confirm_delete_run_button")
                ) {
                    Text("Delete run")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingDeleteRun = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    if (clips.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.VideoLibrary,
                    contentDescription = "Your clips",
                    tint = AccentRed,
                    modifier = Modifier.size(34.dp)
                )
            }
            Text(
                text = stringResource(R.string.clips_empty_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(top = 16.dp)
            )
            Text(
                text = "Rank highlights from a video in Create to see scored clips grouped by run here.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 8.dp)
            )
            Text(
                text = "$runCount run(s) saved",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.tertiary,
                modifier = Modifier.padding(top = 14.dp)
            )
        }
        return
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val gridColumns = when {
            maxWidth < 360.dp -> 1
            maxWidth < 600.dp -> 2
            maxWidth < 840.dp -> 3
            else -> 4
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("clips_list"),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
        // Header + Search + Date filters + Sort chips + Top batch actions
        item(key = "header_controls") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ClipMintBrandHeader(
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Your clips",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${groupedRuns.size} run(s) • $totalMatchedClips clip(s)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Search box
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search")
                            }
                        }
                    },
                    placeholder = { Text("Search clips or video titles...") },
                    singleLine = true,
                    shape = ClipMintInputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("clips_search_input")
                )

                // Date filter pill chips wrap cleanly on all widths
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ClipDateFilter.entries.forEach { filter ->
                        ClipMintPillChip(
                            selected = dateFilter == filter,
                            onClick = { dateFilter = filter },
                            label = { Text(filter.label) },
                            modifier = Modifier.testTag("clips_filter_${filter.name.lowercase()}")
                        )
                    }
                }

                // Sort pill chips wrap cleanly on all widths
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ClipSortMode.entries.forEach { mode ->
                        ClipMintPillChip(
                            selected = sortMode == mode,
                            onClick = { sortMode = mode },
                            label = { Text(mode.label) },
                            modifier = Modifier.testTag("clips_sort_${mode.name.lowercase()}")
                        )
                    }
                }

                if (pendingCount > 0) {
                    Button(
                        onClick = onRenderAllPending,
                        enabled = renderingClipId == null,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentRed,
                            contentColor = Color.White
                        ),
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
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

                if (pendingCount > 0 || renderingClipId != null || !renderMessage.isNullOrBlank()) {
                    val thermalColor = when (thermalSnapshot.level) {
                        ThermalLevel.COOL -> StatusOk
                        ThermalLevel.WARM -> StatusWarn
                        ThermalLevel.HOT, ThermalLevel.CRITICAL -> StatusErr
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        if (!renderMessage.isNullOrBlank()) {
                            Text(
                                text = renderMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (renderMessage.contains("pause", ignoreCase = true) ||
                                    renderMessage.contains("fail", ignoreCase = true) ||
                                    renderMessage.contains("hot", ignoreCase = true)
                                ) StatusWarn else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.testTag("clips_render_message")
                            )
                        }
                        Text(
                            text = "Thermal Guard: ${thermalSnapshot.summary}",
                            style = MaterialTheme.typography.labelSmall,
                            color = thermalColor,
                            modifier = Modifier.testTag("clips_thermal_status")
                        )
                    }
                }

                if (allRenderedClips.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilledTonalButton(
                            onClick = { onDownloadAllZip(allRenderedClips) },
                            enabled = !batchZipInProgress,
                            shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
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
                                    else "Download all (${allRenderedClips.size}) • ZIP",
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (lastBatchZipFile != null && lastBatchZipFile.exists() && !batchZipInProgress) {
                                OutlinedButton(
                                    onClick = { saveZipLauncher.launch(lastBatchZipFile.name) },
                                    shape = CircleShape,
                                    border = clipMintCardBorder(),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("clips_save_zip_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SaveAlt,
                                        contentDescription = "Save ZIP to folder",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            val intent = BatchZipExporter.buildZipShareIntent(
                                                context = context,
                                                zipFile = lastBatchZipFile,
                                                title = "ClipMint batch (${allRenderedClips.size} clips)"
                                            )
                                            context.startActivity(
                                                android.content.Intent.createChooser(intent, "Share clips ZIP")
                                            )
                                        }.onFailure {
                                            Toast.makeText(context, "Could not share ZIP.", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    shape = CircleShape,
                                    border = clipMintCardBorder(),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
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

        if (groupedRuns.isEmpty()) {
            item(key = "no_matches") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = clipMintCardColors(),
                    border = clipMintCardBorder(),
                    shape = ClipMintCardShape
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "No matching clips",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Try clearing your search or choosing a wider date filter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        TextButton(
                            onClick = {
                                searchQuery = ""
                                dateFilter = ClipDateFilter.ANY_TIME
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Reset filters")
                        }
                    }
                }
            }
        }

        // Grouped by run: header card + 2-column grid rows
        groupedRuns.forEach { group ->
            item(key = "run_header_${group.runId}") {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .testTag("run_header_${group.runId}"),
                    colors = clipMintCardColors(),
                    border = clipMintCardBorder(),
                    shape = ClipMintCardShape
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        val dateText = formatRunDate(group.createdAtMillis)
                        Text(
                            text = buildString {
                                append("${group.clips.size} clip(s)")
                                if (group.renderedClips.isNotEmpty() && group.renderedClips.size < group.clips.size) {
                                    append(" (${group.renderedClips.size} ready)")
                                }
                                if (dateText.isNotBlank()) {
                                    append(" • $dateText")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    if (group.renderedClips.isNotEmpty()) {
                                        onDownloadAllZip(group.renderedClips)
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Render at least one clip in this run first.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                enabled = !batchZipInProgress && group.renderedClips.isNotEmpty(),
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("run_zip_${group.runId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.FolderZip,
                                    contentDescription = "Download run ZIP",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (group.renderedClips.isNotEmpty()) "ZIP (${group.renderedClips.size})" else "ZIP",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            OutlinedButton(
                                onClick = { pendingDeleteRun = group },
                                shape = CircleShape,
                                border = clipMintCardBorder(),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusErr),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("run_delete_${group.runId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Delete run",
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Delete run", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            val rows = group.clips.chunked(gridColumns)
            items(
                items = rows,
                key = { row -> "run_${group.runId}_row_${row.joinToString("_") { it.id.toString() }}" }
            ) { rowClips ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    rowClips.forEach { clip ->
                        ClipGridCard(
                            clip = clip,
                            isThisRendering = renderingClipId == clip.id,
                            anyRendering = renderingClipId != null,
                            renderMessage = renderMessage,
                            onRenderClip = onRenderClip,
                            onPlayClip = onPlayClip,
                            onBoostClip = onBoostClip,
                            onSaveToGallery = onSaveToGallery,
                            onDeleteClip = onDeleteClip,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(gridColumns - rowClips.size) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        item(key = "bottom_pad") {
            Spacer(Modifier.height(10.dp))
        }
        }
    }
}
