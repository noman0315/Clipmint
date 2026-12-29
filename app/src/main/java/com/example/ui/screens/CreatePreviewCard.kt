package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.SportsEsports
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.ranking.ParsedPromptOptions
import com.example.core.ranking.PromptParser
import com.example.core.render.AssCaptionGenerator
import com.example.core.render.ClipRenderer
import com.example.core.render.FaceLayoutAnalyzer
import com.example.data.local.CreateEditDefaults
import com.example.data.model.VideoQuality
import com.example.ui.theme.ClipMintCardShape
import com.example.ui.theme.clipMintCardBorder
import com.example.ui.theme.clipMintCardColors
import java.io.File

private fun fontFileForName(fontName: String): String {
    return when (fontName.trim().lowercase()) {
        "montserrat black" -> "montserrat_black.ttf"
        "montserrat extrabold" -> "montserrat_extrabold.ttf"
        "anton" -> "anton.ttf"
        "bebas neue" -> "bebas_neue.ttf"
        "poppins black" -> "poppins_black.ttf"
        "archivo black" -> "archivo_black.ttf"
        "lilita one" -> "lilita_one.ttf"
        "luckiest guy" -> "luckiest_guy.ttf"
        "bangers" -> "bangers.ttf"
        "permanent marker" -> "permanent_marker.ttf"
        "bungee" -> "bungee.ttf"
        "noto naskh arabic" -> "noto_naskh_arabic.ttf"
        else -> "montserrat_black.ttf"
    }
}

private fun parseHexColor(hex: String, fallback: Color): Color {
    val clean = hex.trim().removePrefix("#")
    return if (clean.length == 6) {
        try {
            Color(android.graphics.Color.parseColor("#$clean"))
        } catch (_: IllegalArgumentException) {
            fallback
        }
    } else {
        fallback
    }
}

private fun ratioFloat(aspectRatio: String): Float {
    return when (aspectRatio) {
        "4:5" -> 4f / 5f
        "1:1" -> 1f
        "16:9" -> 16f / 9f
        else -> 9f / 16f
    }
}

private fun kindDisplayLabel(kind: String?): String = when (kind) {
    "stream" -> "Stream or gaming"
    "vlog" -> "Vlog"
    "podcast" -> "Podcast or interview"
    "tutorial" -> "Tutorial"
    "sports" -> "Sports or fights"
    "other" -> "Something else"
    else -> "Work it out"
}

private fun decodeLogoBitmap(path: String?): Bitmap? {
    if (path.isNullOrBlank()) return null
    val file = File(path)
    if (!file.exists() || file.length() <= 0L) return null
    return try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        var sample = 1
        while (opts.outWidth / sample > 256 || opts.outHeight / sample > 256) {
            sample *= 2
        }
        BitmapFactory.decodeFile(
            file.absolutePath,
            BitmapFactory.Options().apply { inSampleSize = sample }
        )
    } catch (_: Throwable) {
        null
    }
}

@Composable
fun CreatePreviewCard(
    effectiveAspectRatio: String,
    effectiveKind: String?,
    effectiveClipCount: Int?,
    promptCountWins: Boolean,
    promptParsed: ParsedPromptOptions,
    editDefaults: CreateEditDefaults,
    quality: VideoQuality,
    resolvedLogoPath: String?,
    hasStockKeys: Boolean,
    languageCode: String = "",
    captionsOnly: Boolean = false
) {
    val context = LocalContext.current
    val use720p = quality == VideoQuality.P720
    val (outW, outH) = remember(effectiveAspectRatio, use720p) {
        ClipRenderer.outputDimensions(effectiveAspectRatio, use720p)
    }
    val frameRatio = remember(effectiveAspectRatio) { ratioFloat(effectiveAspectRatio) }
    val isStream = effectiveKind == "stream"
    val isWideOutput = remember(effectiveAspectRatio) {
        FaceLayoutAnalyzer.isWideOutputAspect(effectiveAspectRatio)
    }
    val isGridLayout = !captionsOnly && !isWideOutput && editDefaults.layoutMode == "grid"
    val isSplitScreen = !captionsOnly && !isWideOutput && !isGridLayout && (
        editDefaults.layoutMode == "stacked" ||
            (editDefaults.layoutMode == "auto" && isStream)
        )

    val preset = AssCaptionGenerator.PRESETS[editDefaults.captionPreset.lowercase()]
        ?: AssCaptionGenerator.PRESETS.getValue("bold")
    val captionsVisible = captionsOnly || editDefaults.captionPreset.lowercase() != "off"
    val baseLang = remember(languageCode) {
        languageCode.trim().lowercase().substringBefore('-').substringBefore('_')
    }
    val isRtlLang = baseLang in setOf("ur", "ar", "fa")
    val chosenFontName = if (isRtlLang) {
        "Noto Naskh Arabic"
    } else {
        editDefaults.captionFont.ifBlank { preset.fontName }
    }
    val fontFamily = remember(chosenFontName) {
        try {
            val tf = Typeface.createFromAsset(context.assets, "fonts/${fontFileForName(chosenFontName)}")
            FontFamily(tf)
        } catch (_: Throwable) {
            FontFamily.Default
        }
    }

    val spokenColor = remember(editDefaults.spokenWordColor, preset.activeHex) {
        parseHexColor(editDefaults.spokenWordColor.ifBlank { preset.activeHex }, Color(0xFFFFE14D))
    }
    val otherColor = remember(editDefaults.otherWordsColor, preset.primaryHex) {
        parseHexColor(editDefaults.otherWordsColor.ifBlank { preset.primaryHex }, Color.White)
    }
    val edgeColor = remember(preset.edgeHex) {
        parseHexColor(preset.edgeHex, Color.Black)
    }

    val logoBitmap = remember(resolvedLogoPath, editDefaults.showLogo) {
        if (editDefaults.showLogo) decodeLogoBitmap(resolvedLogoPath) else null
    }

    val planSummary = remember(
        effectiveClipCount,
        promptCountWins,
        promptParsed,
        effectiveKind,
        effectiveAspectRatio,
        isSplitScreen,
        editDefaults,
        hasStockKeys,
        captionsOnly,
        isRtlLang
    ) {
        val parts = mutableListOf<String>()
        if (captionsOnly) {
            parts.add("Captions only (full video, no cutting)")
        } else if (promptParsed.exactRange != null) {
            parts.add(
                "Exact cut ${PromptParser.formatSeconds(promptParsed.exactRange.startSeconds)}–" +
                    PromptParser.formatSeconds(promptParsed.exactRange.endSeconds)
            )
        } else {
            val countText = when {
                effectiveClipCount != null && promptCountWins -> "$effectiveClipCount clips (from prompt)"
                effectiveClipCount != null -> "$effectiveClipCount clips"
                else -> "Auto (~1 clip / 4 min)"
            }
            parts.add(countText)
        }
        val minS = promptParsed.minClipSeconds
        val maxS = promptParsed.maxClipSeconds
        if (!captionsOnly && promptParsed.exactRange == null && minS != null && maxS != null) {
            parts.add(if (minS == maxS) "~${minS}s" else "${minS}–${maxS}s")
        }
        if (!captionsOnly) {
            parts.add(kindDisplayLabel(effectiveKind))
        }
        parts.add(
            when {
                isGridLayout -> FaceLayoutAnalyzer.displayLabelForMode("grid")
                isSplitScreen -> FaceLayoutAnalyzer.displayLabelForMode("stacked")
                editDefaults.layoutMode == "reframe" || editDefaults.layoutMode == "facetrack" ->
                    FaceLayoutAnalyzer.displayLabelForMode("reframe")
                editDefaults.layoutMode == "center" -> FaceLayoutAnalyzer.displayLabelForMode("center")
                else -> "Auto (4 smart layouts)"
            }
        )
        buildString {
            append(parts.joinToString(" • "))
            val extras = mutableListOf<String>()
            if (!captionsOnly) {
                if (editDefaults.cutPausesAndFillers) extras.add("cut pauses")
                if (editDefaults.punchIns && !isGridLayout && !isSplitScreen && editDefaults.layoutMode != "center") {
                    extras.add("spike zoom")
                }
                if (editDefaults.autoBRoll && !isStream && !isGridLayout && hasStockKeys) extras.add("B-roll")
                if (editDefaults.musicEnabled) extras.add("music (${editDefaults.musicLevel})")
                if (editDefaults.addSfx) extras.add("SFX")
                if (editDefaults.replayOpener && !isGridLayout) extras.add("loudest opener")
            }
            if (editDefaults.voiceBoostLevel != "off") extras.add("voice boost (${editDefaults.voiceBoostLevel})")
            if (isRtlLang) extras.add("RTL Noto Naskh Arabic")
            if (extras.isNotEmpty()) {
                append("\nEdits: ")
                append(extras.joinToString(", "))
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("create_live_preview_card"),
        colors = clipMintCardColors(),
        border = clipMintCardBorder(),
        shape = ClipMintCardShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Live preview",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = clipMintCardBorder()
                ) {
                    Text(
                        text = "$effectiveAspectRatio • ${outW}×${outH}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Phone-shaped preview frame scaled safely to fit available width & height while keeping ratio
            val desiredMaxFrameWidth = when (effectiveAspectRatio) {
                "16:9" -> 320.dp
                "1:1" -> 240.dp
                "4:5" -> 224.dp
                else -> 210.dp
            }
            val frameCorner = if (effectiveAspectRatio == "16:9") 14.dp else 24.dp

            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val maxHeightCap = 360.dp
                val maxWidthForHeight = (maxHeightCap * frameRatio)
                val boundedWidth = minOf(maxWidth, desiredMaxFrameWidth, maxWidthForHeight)
                    .coerceAtLeast(120.dp)

                Box(
                    modifier = Modifier
                        .width(boundedWidth)
                        .clip(RoundedCornerShape(frameCorner))
                        .background(Color(0xFF0A0A0A))
                        .border(
                            width = 3.dp,
                            color = MaterialTheme.colorScheme.outline,
                            shape = RoundedCornerShape(frameCorner)
                        )
                        .padding(4.dp)
                ) {
                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(frameRatio)
                        .clip(RoundedCornerShape((frameCorner - 4.dp).coerceAtLeast(8.dp)))
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0xFF1E222B), Color(0xFF121419))
                            )
                        )
                ) {
                    val density = LocalDensity.current
                    val widthPx = with(density) { maxWidth.toPx() }
                    val heightPx = with(density) { maxHeight.toPx() }
                    val shortSidePx = minOf(widthPx, heightPx).coerceAtLeast(100f)

                    // Background areas: Grid blur-fill vs Split screen vs Single frame
                    if (isGridLayout) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color(0xFF282E3A), Color(0xFF1A1F28), Color(0xFF282E3A))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(16f / 9f)
                                    .background(Color(0xFF0E1014))
                                    .padding(3.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                repeat(3) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(1f),
                                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        repeat(3) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .fillMaxHeight()
                                                    .background(Color(0xFF2E3544), RoundedCornerShape(2.dp))
                                            )
                                        }
                                    }
                                }
                            }
                            Text(
                                text = "Blur fill • full grid kept",
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 12.dp)
                            )
                        }
                    } else if (isSplitScreen) {
                        Column(modifier = Modifier.fillMaxSize()) {
                            // Top creator cam area
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(0.36f)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF2B2338), Color(0xFF1C1726))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Videocam,
                                        contentDescription = "Creator webcam area",
                                        tint = Color(0xFFD1C4E9),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = "Facecam (locked)",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFFEAE4F5)
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(Color.White.copy(alpha = 0.22f))
                            )
                            // Bottom gameplay / PC screen area
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(0.64f)
                                    .background(
                                        Brush.linearGradient(
                                            listOf(Color(0xFF14242E), Color(0xFF0E171D))
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.SportsEsports,
                                        contentDescription = "Gameplay screen area",
                                        tint = Color(0xFF90CAF9),
                                        modifier = Modifier.size(22.dp)
                                    )
                                    Text(
                                        text = "Gameplay (locked)",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = Color(0xFFD6E9F8)
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = if (editDefaults.layoutMode == "facetrack" || editDefaults.layoutMode == "reframe") {
                                        Icons.Filled.Face
                                    } else {
                                        Icons.Filled.CropFree
                                    },
                                    contentDescription = "Video framing preview",
                                    tint = Color.White.copy(alpha = 0.5f),
                                    modifier = Modifier.size(26.dp)
                                )
                                Text(
                                    text = when (editDefaults.layoutMode) {
                                        "reframe", "facetrack" -> FaceLayoutAnalyzer.displayLabelForMode("reframe")
                                        "center" -> FaceLayoutAnalyzer.displayLabelForMode("center")
                                        else -> "Auto (4 smart layouts)"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.65f)
                                )
                            }
                        }
                    }

                    // Single caption track only: top hook/title overlay removed from rendered preview.

                    // Corner logo preview (only when enabled and file exists)
                    if (logoBitmap != null) {
                        val logoAlignment = when (editDefaults.logoCorner) {
                            "top_left" -> Alignment.TopStart
                            "bottom_left" -> Alignment.BottomStart
                            "bottom_right" -> Alignment.BottomEnd
                            else -> Alignment.TopEnd
                        }
                        Box(
                            modifier = Modifier
                                .align(logoAlignment)
                                .padding(8.dp)
                                .size(24.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(Color.Black.copy(alpha = 0.4f))
                                .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(5.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = logoBitmap.asImageBitmap(),
                                contentDescription = "Brand logo preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Reaction emoji overlays disabled so faces stay clean.

                    // Sample caption preview
                    if (captionsVisible) {
                        val sizeMult = AssCaptionGenerator.SIZE_MULTIPLIERS[editDefaults.captionSize.lowercase()] ?: 0.85
                        val fontSp = with(density) {
                            (shortSidePx * preset.sizeFraction.toFloat() * sizeMult.toFloat() * 1.15f)
                                .coerceIn(10f, 38f)
                                .toSp()
                        }
                        val verticalAlign = when (editDefaults.captionPlacementLabel) {
                            "Top" -> Alignment.TopCenter
                            "Middle" -> Alignment.Center
                            "Auto" -> if (isSplitScreen) Alignment.Center else Alignment.BottomCenter
                            else -> Alignment.BottomCenter
                        }
                        val topPad = if (editDefaults.captionPlacementLabel == "Top") {
                            if (editDefaults.keepClipTitleOnTop || editDefaults.showHookLine) 32.dp else 14.dp
                        } else 0.dp
                        val bottomPad = when (editDefaults.captionPlacementLabel) {
                            "Bottom", "Auto" -> if (effectiveAspectRatio == "16:9") 12.dp else 22.dp
                            else -> 0.dp
                        }

                        val (rawW1, rawW2, rawW3) = if (isRtlLang) {
                            if (baseLang == "ur") {
                                Triple("یہ", "کلپ", "شاندار ہے")
                            } else {
                                Triple("هذا", "المقطع", "رائع")
                            }
                        } else {
                            Triple(
                                if (preset.upperCase) "THIS" else "This",
                                if (preset.upperCase) "CLIP" else "clip",
                                if (preset.upperCase) "HITS" else "hits"
                            )
                        }
                        val annotated = buildAnnotatedString {
                            withStyle(SpanStyle(color = otherColor)) { append("$rawW1 ") }
                            withStyle(SpanStyle(color = spokenColor)) { append(rawW2) }
                            withStyle(SpanStyle(color = otherColor)) { append(" $rawW3") }
                        }

                        Box(
                            modifier = Modifier
                                .align(verticalAlign)
                                .padding(
                                    start = 8.dp,
                                    end = 8.dp,
                                    top = topPad,
                                    bottom = bottomPad
                                )
                                .then(
                                    if (preset.opaqueBox) {
                                        Modifier
                                            .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(4.dp))
                                            .padding(horizontal = 6.dp, vertical = 2.dp)
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            Text(
                                text = annotated,
                                style = TextStyle(
                                    fontFamily = fontFamily,
                                    fontSize = fontSp,
                                    fontWeight = if (isRtlLang) FontWeight.Bold else FontWeight.Black,
                                    letterSpacing = if (isRtlLang) 0.sp else preset.spacing.sp * 0.4f,
                                    textDirection = if (isRtlLang) TextDirection.Rtl else TextDirection.ContentOrLtr,
                                    textAlign = TextAlign.Center,
                                    shadow = if (!preset.opaqueBox) {
                                        Shadow(
                                            color = edgeColor,
                                            offset = Offset(2f, 2f),
                                            blurRadius = 3f
                                        )
                                    } else {
                                        null
                                    }
                                ),
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "Captions off",
                                fontSize = 9.sp,
                                color = Color.White.copy(alpha = 0.75f)
                            )
                        }
                    }
                }
                }
            }

            // Plan summary + output resolution below the frame
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Plan summary",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${outW}×${outH} (${quality.label})",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = planSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("create_preview_summary")
                )
            }
        }
    }
}
