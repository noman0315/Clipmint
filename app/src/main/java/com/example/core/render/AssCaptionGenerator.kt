package com.example.core.render

import com.example.core.media.TranscriptWord
import kotlin.math.roundToInt

data class CaptionPresetStyle(
    val id: String,
    val label: String,
    val fontName: String,
    val fontFile: String,
    val sizeFraction: Double,
    val outlineFraction: Double,
    val shadowFraction: Double,
    val spacing: Int,
    val primaryHex: String,   // RRGGBB
    val activeHex: String,    // RRGGBB
    val edgeHex: String,      // RRGGBB
    val upperCase: Boolean,
    val wordsPerLine: Int,
    val maxChars: Int,
    val popEffect: Boolean,
    val opaqueBox: Boolean
)

/**
 * Generates Advanced SubStation Alpha (.ass) word-by-word highlighted subtitles
 * using the exact style presets and size multipliers from ClipMint Appendix B.
 */
object AssCaptionGenerator {

    val PRESETS: Map<String, CaptionPresetStyle> = linkedMapOf(
        "bold" to CaptionPresetStyle(
            id = "bold", label = "Bold", fontName = "Montserrat Black", fontFile = "montserrat_black.ttf",
            sizeFraction = 0.084, outlineFraction = 0.0095, shadowFraction = 0.004, spacing = 0,
            primaryHex = "FFFFFF", activeHex = "FFE14D", edgeHex = "000000",
            upperCase = true, wordsPerLine = 3, maxChars = 18, popEffect = true, opaqueBox = false
        ),
        "punch" to CaptionPresetStyle(
            id = "punch", label = "Punch", fontName = "Anton", fontFile = "anton.ttf",
            sizeFraction = 0.112, outlineFraction = 0.0085, shadowFraction = 0.006, spacing = 1,
            primaryHex = "FFFFFF", activeHex = "4DFF7C", edgeHex = "000000",
            upperCase = true, wordsPerLine = 2, maxChars = 14, popEffect = true, opaqueBox = false
        ),
        "clean" to CaptionPresetStyle(
            id = "clean", label = "Clean", fontName = "Montserrat ExtraBold", fontFile = "montserrat_extrabold.ttf",
            sizeFraction = 0.056, outlineFraction = 0.013, shadowFraction = 0.0, spacing = 0,
            primaryHex = "FFFFFF", activeHex = "FFD54A", edgeHex = "000000",
            upperCase = false, wordsPerLine = 4, maxChars = 26, popEffect = false, opaqueBox = true
        ),
        "comic" to CaptionPresetStyle(
            id = "comic", label = "Comic", fontName = "Bangers", fontFile = "bangers.ttf",
            sizeFraction = 0.104, outlineFraction = 0.0095, shadowFraction = 0.005, spacing = 2,
            primaryHex = "FFFFFF", activeHex = "FFD43B", edgeHex = "3B1F6E",
            upperCase = true, wordsPerLine = 3, maxChars = 18, popEffect = true, opaqueBox = false
        )
    )

    val SIZE_MULTIPLIERS: Map<String, Double> = mapOf(
        "s" to 0.56,
        "m" to 0.85,
        "l" to 1.20,
        "xl" to 1.56
    )

    fun rgbToAssColor(rrggbb: String, alphaHex: String = "00"): String {
        val clean = rrggbb.removePrefix("#").padStart(6, '0').take(6)
        val r = clean.substring(0, 2)
        val g = clean.substring(2, 4)
        val b = clean.substring(4, 6)
        return "&H$alphaHex$b$g$r"
    }

    fun formatAssTime(seconds: Double): String {
        val safe = seconds.coerceAtLeast(0.0)
        val totalCs = (safe * 100.0).roundToInt()
        val cs = totalCs % 100
        val totalSec = totalCs / 100
        val s = totalSec % 60
        val totalMin = totalSec / 60
        val m = totalMin % 60
        val h = totalMin / 60
        return String.format(java.util.Locale.US, "%d:%02d:%02d.%02d", h, m, s, cs)
    }

    fun generateAss(
        words: List<TranscriptWord>,
        clipStartSeconds: Double,
        clipDurationSeconds: Double,
        width: Int,
        height: Int,
        presetId: String = "bold",
        sizeId: String = "m",
        placementFraction: Double = 0.72, // 0.25 (top) to 0.88 (bottom)
        activeColorOverride: String? = null,
        primaryColorOverride: String? = null,
        fontNameOverride: String? = null,
        hookLine: String? = null,
        persistentTitle: String? = null,
        customTextOverlay: String? = null,
        emojiEnabled: Boolean = false,
        wordOverrides: Map<Int, String> = emptyMap(),
        reactionEmoji: String = "",
        reactionStartSec: Double = 0.0,
        reactionDurationSec: Double? = null,
        timeOffsetSec: Double = 0.0,
        keptSegments: List<TimeWindow>? = null,
        languageCode: String? = null
    ): String {
        val preset = PRESETS[presetId.lowercase()] ?: PRESETS.getValue("bold")
        val sizeKey = sizeId.lowercase()
        val sizeMult = SIZE_MULTIPLIERS[sizeKey] ?: 0.85
        val shortSide = minOf(width, height).toDouble()
        val fontSize = (shortSide * preset.sizeFraction * sizeMult).roundToInt().coerceAtLeast(24)
        val strokeMult = sizeMult.coerceIn(0.55, 1.45)
        val outline = (shortSide * preset.outlineFraction * strokeMult).coerceAtLeast(1.0)
        val shadow = (shortSide * preset.shadowFraction * strokeMult).coerceAtLeast(0.0)

        val primaryColor = rgbToAssColor(primaryColorOverride ?: preset.primaryHex)
        val activeColor = rgbToAssColor(activeColorOverride ?: preset.activeHex)
        val edgeColor = rgbToAssColor(preset.edgeHex)
        val backColor = if (preset.opaqueBox) "&H80000000" else "&H00000000"
        val borderStyle = if (preset.opaqueBox) 3 else 1

        val normalizedLang = languageCode?.trim()?.lowercase().orEmpty()
        val isRtl = normalizedLang in setOf("ur", "ar", "fa") ||
            containsRtlArabicScript(hookLine.orEmpty()) ||
            containsRtlArabicScript(persistentTitle.orEmpty()) ||
            containsRtlArabicScript(customTextOverlay.orEmpty()) ||
            words.any { containsRtlArabicScript(it.word) }

        val fontName = if (isRtl) {
            "Noto Naskh Arabic"
        } else {
            fontNameOverride?.takeIf { it.isNotBlank() } ?: preset.fontName
        }
        val styleSpacing = if (isRtl) 0 else preset.spacing
        val shouldUpperCase = preset.upperCase && !isRtl
        val allowPopEffect = preset.popEffect && !isRtl

        val clampedPlacement = placementFraction.takeIf { it.isFinite() }?.coerceIn(0.10, 0.90) ?: 0.84
        val posX = width / 2
        val safeMarginY = (fontSize * 0.95).roundToInt().coerceAtLeast(54)
        val rawPosY = (clampedPlacement * height).roundToInt()
        val posY = rawPosY.coerceIn(safeMarginY, (height - safeMarginY).coerceAtLeast(safeMarginY))
        val posTag = "{\\an5\\pos($posX,$posY)}"

        val titleSize = (shortSide * 0.052).roundToInt().coerceAtLeast(22)
        val reactionSize = (shortSide * 0.11).roundToInt().coerceAtLeast(44)

        val effectiveDuration = if (!keptSegments.isNullOrEmpty()) {
            keptSegments.sumOf { (it.endSec - it.startSec).coerceAtLeast(0.0) }.coerceAtLeast(0.5)
        } else clipDurationSeconds

        val outlineStr = String.format(java.util.Locale.US, "%.1f", outline)
        val shadowStr = String.format(java.util.Locale.US, "%.1f", shadow)

        val safeMarginX = maxOf(64, (width * 0.08).roundToInt())
        val sb = StringBuilder()
        sb.appendLine("[Script Info]")
        sb.appendLine("ScriptType: v4.00+")
        sb.appendLine("PlayResX: $width")
        sb.appendLine("PlayResY: $height")
        sb.appendLine("WrapStyle: 0")
        sb.appendLine("ScaledBorderAndShadow: yes")
        sb.appendLine()
        sb.appendLine("[V4+ Styles]")
        sb.appendLine("Format: Name, Fontname, Fontsize, PrimaryColour, SecondaryColour, OutlineColour, BackColour, Bold, Italic, Underline, StrikeOut, ScaleX, ScaleY, Spacing, Angle, BorderStyle, Outline, Shadow, Alignment, MarginL, MarginR, MarginV, Encoding")
        sb.appendLine("Style: Default,$fontName,$fontSize,$primaryColor,$activeColor,$edgeColor,$backColor,-1,0,0,0,100,100,$styleSpacing,0,$borderStyle,$outlineStr,$shadowStr,5,$safeMarginX,$safeMarginX,0,1")
        sb.appendLine("Style: Title,$fontName,$titleSize,&H00FFFFFF,&H00FFE14D,&H00000000,&H80000000,-1,0,0,0,100,100,0,0,3,6,0,8,$safeMarginX,$safeMarginX,${(height * 0.06).roundToInt()},1")
        sb.appendLine("Style: CustomText,$fontName,${(titleSize * 0.92).roundToInt().coerceAtLeast(22)},&H00FFE14D,&H00FFFFFF,&H00000000,&H88000000,-1,0,0,0,100,100,0,0,3,5,0,8,$safeMarginX,$safeMarginX,${(height * 0.14).roundToInt()},1")
        sb.appendLine("Style: Reaction,$fontName,$reactionSize,&H00FFFFFF,&H00FFFFFF,&H00000000,&H00000000,-1,0,0,0,100,100,0,0,1,2,2,7,48,48,${(height * 0.06).roundToInt()},1")
        sb.appendLine()
        sb.appendLine("[Events]")
        sb.appendLine("Format: Layer, Start, End, Style, Name, MarginL, MarginR, MarginV, Effect, Text")

        // Optional persistent title or 2.6s hook line
        val totalTimelineDuration = effectiveDuration + timeOffsetSec.coerceAtLeast(0.0)
        val titleText = persistentTitle?.trim()?.take(90)?.takeIf { it.isNotEmpty() }
        val hookText = hookLine?.trim()?.take(60)?.takeIf { it.isNotEmpty() }
        if (titleText != null) {
            sb.appendLine(
                "Dialogue: 1,${formatAssTime(0.0)},${formatAssTime(totalTimelineDuration)},Title,,0,0,0,,${formatDirectionalText(escapeAss(titleText), isRtl)}"
            )
        } else if (hookText != null) {
            val hookEnd = minOf(2.6, totalTimelineDuration)
            sb.appendLine(
                "Dialogue: 1,${formatAssTime(0.0)},${formatAssTime(hookEnd)},Title,,0,0,0,,${formatDirectionalText(escapeAss(hookText), isRtl)}"
            )
        }

        val customText = customTextOverlay?.trim()?.take(100)?.takeIf { it.isNotEmpty() }
        if (customText != null) {
            sb.appendLine(
                "Dialogue: 1,${formatAssTime(0.0)},${formatAssTime(totalTimelineDuration)},CustomText,,0,0,0,,${formatDirectionalText(escapeAss(customText), isRtl)}"
            )
        }

        // Optional reaction emoji badge (timed on big moment if reactionDurationSec != null)
        if (reactionEmoji.isNotBlank()) {
            val rStart = (reactionStartSec + timeOffsetSec).coerceIn(0.0, (totalTimelineDuration - 0.3).coerceAtLeast(0.0))
            val rEnd = if (reactionDurationSec != null && reactionDurationSec > 0.0) {
                (rStart + reactionDurationSec).coerceAtMost(totalTimelineDuration)
            } else {
                totalTimelineDuration
            }
            sb.appendLine(
                "Dialogue: 2,${formatAssTime(rStart)},${formatAssTime(rEnd)},Reaction,,0,0,0,,${escapeAss(reactionEmoji)}"
            )
        }

        // Helper to map relative time through keptSegments if pauses/fillers were cut
        fun remapTime(relTime: Double): Double? {
            if (keptSegments.isNullOrEmpty() || keptSegments.size == 1 && keptSegments[0].startSec == 0.0 && keptSegments[0].endSec == clipDurationSeconds) {
                return relTime.coerceIn(0.0, effectiveDuration)
            }
            var acc = 0.0
            for (seg in keptSegments) {
                if (relTime >= seg.startSec && relTime <= seg.endSec) {
                    return acc + (relTime - seg.startSec)
                }
                acc += (seg.endSec - seg.startSec)
            }
            return null
        }

        // Group words into short punchy lines
        var relativeIdx = 0
        val rawClipWords = words.mapNotNull { w ->
            val relStart = w.start - clipStartSeconds
            val relEnd = w.end - clipStartSeconds
            if (relEnd <= 0.0 || relStart >= clipDurationSeconds) return@mapNotNull null
            val currentIdx = relativeIdx++
            val overridden = wordOverrides[currentIdx]?.trim()
            val rawToken = if (!overridden.isNullOrEmpty()) overridden else w.word
            if (rawToken.isBlank()) return@mapNotNull null

            val mappedStart = remapTime(relStart.coerceIn(0.0, clipDurationSeconds)) ?: return@mapNotNull null
            val mappedEnd = remapTime(relEnd.coerceIn(relStart.coerceIn(0.0, clipDurationSeconds) + 0.05, clipDurationSeconds))
                ?: (mappedStart + 0.25).coerceAtMost(effectiveDuration)
            TranscriptWord(
                word = rawToken,
                start = mappedStart.coerceIn(0.0, effectiveDuration),
                end = mappedEnd.coerceIn(mappedStart.coerceIn(0.0, effectiveDuration) + 0.05, effectiveDuration)
            )
        }

        // Strip non-spoken cues ((LAUGHS), (BELL RINGS), [music], ♪, >>) and deduplicate rolling repeats
        val cleanedWords = sanitizeAndDedupeWords(rawClipWords).map { w ->
            val baseText = if (shouldUpperCase && !containsRtlArabicScript(w.word)) {
                w.word.uppercase()
            } else {
                w.word
            }
            val emoji = if (emojiEnabled) AutoEditPlanner.emojiForWord(w.word) else null
            val finalWord = if (emoji != null) "$baseText $emoji" else baseText
            w.copy(word = finalWord)
        }

        // Strictly max 4 words at a time, centered inside generous horizontal safe margins.
        val effWordsPerLine = when (sizeKey) {
            "xl" -> minOf(preset.wordsPerLine, 2)
            "l" -> minOf(preset.wordsPerLine, 3)
            "s" -> minOf(maxOf(preset.wordsPerLine, 4), 4)
            else -> minOf(preset.wordsPerLine, 4)
        }.coerceIn(1, 4)
        val usableWidthPx = (width - safeMarginX * 2).coerceAtLeast(160)
        val approxCharsPerLine = (usableWidthPx / (fontSize * 0.62)).toInt().coerceIn(8, 28)
        val sizeCharCap = when (sizeKey) {
            "xl" -> minOf(preset.maxChars, 12)
            "l" -> minOf(preset.maxChars, 16)
            "s" -> minOf(maxOf(preset.maxChars, 22), 26)
            else -> minOf(preset.maxChars, 22)
        }
        val effMaxChars = minOf(sizeCharCap, approxCharsPerLine).coerceAtLeast(8)
        val groups = groupWords(cleanedWords, effWordsPerLine, effMaxChars)
        for (group in groups) {
            for (activeIdx in group.indices) {
                val activeWord = group[activeIdx]
                val nextStart = if (activeIdx + 1 < group.size) group[activeIdx + 1].start else activeWord.end
                val endT = maxOf(activeWord.start + 0.08, nextStart).coerceAtMost(effectiveDuration)

                val lineText = buildString {
                    append(posTag)
                    if (isRtl) append("\u202B\u200F")
                    group.forEachIndexed { idx, w ->
                        if (idx > 0) append(" ")
                        val escaped = escapeAss(w.word)
                        if (idx == activeIdx) {
                            if (allowPopEffect) {
                                append("{\\fscx114\\fscy114\\c$activeColor&}$escaped{\\fscx100\\fscy100\\c$primaryColor&}")
                            } else {
                                append("{\\c$activeColor&}$escaped{\\c$primaryColor&}")
                            }
                        } else {
                            append(escaped)
                        }
                    }
                    if (isRtl) append("\u202C")
                }
                sb.appendLine(
                    "Dialogue: 0,${formatAssTime(activeWord.start + timeOffsetSec)},${formatAssTime(endT + timeOffsetSec)},Default,,0,0,0,,$lineText"
                )
            }
        }
        return sb.toString()
    }

    fun containsRtlArabicScript(text: String): Boolean {
        return text.any { ch ->
            ch in '\u0600'..'\u06FF' ||
                ch in '\u0750'..'\u077F' ||
                ch in '\u08A0'..'\u08FF' ||
                ch in '\uFB50'..'\uFDFF' ||
                ch in '\uFE70'..'\uFEFF'
        }
    }

    private fun formatDirectionalText(text: String, isRtl: Boolean): String {
        return if (isRtl || containsRtlArabicScript(text)) "\u202B\u200F$text\u202C" else text
    }

    private fun groupWords(
        words: List<TranscriptWord>,
        maxWords: Int,
        maxChars: Int
    ): List<List<TranscriptWord>> {
        val groups = mutableListOf<List<TranscriptWord>>()
        var current = mutableListOf<TranscriptWord>()
        var charLen = 0
        for (w in words) {
            val projected = charLen + w.word.length + if (current.isEmpty()) 0 else 1
            if (current.isNotEmpty() && (current.size >= maxWords || projected > maxChars)) {
                groups.add(current)
                current = mutableListOf()
                charLen = 0
            }
            current.add(w)
            charLen += w.word.length + if (current.size <= 1) 0 else 1
        }
        if (current.isNotEmpty()) groups.add(current)
        return groups
    }

    private val inlineCueRegex = Regex("""\([^)]*\)|\[[^\]]*]|\*[^*]*\*|♪[^♪]*♪|[♪♫]+|>{2,}""")
    private val nonSpokenCueWords = setOf(
        "laughs", "laughing", "laughter", "chuckles", "chuckle", "giggles",
        "music", "singing", "applause", "cheering", "cheers", "clapping",
        "bell", "rings", "ringing", "beep", "sigh", "sighs", "gasp", "gasps",
        "cough", "coughs", "snicker", "snickers", "groan", "groans", "scream",
        "screams", "screaming", "silence", "inaudible", "crosstalk", "sfx", "sound", "sounds"
    )

    /**
     * Removes non-spoken transcript cues such as (LAUGHS), (BELL RINGS), [music], *sighs*,
     * music notes, and speaker chevrons (>>), including cues split across consecutive tokens.
     * Then removes consecutive duplicate words and rolling overlapping phrases (e.g. from
     * auto-generated YouTube SRT lines where "WHY I SHOULD'VE" repeats twice).
     */
    internal fun sanitizeAndDedupeWords(words: List<TranscriptWord>): List<TranscriptWord> {
        if (words.isEmpty()) return emptyList()

        // Pass 1: strip inline & multi-token bracketed/parenthesized/asterisk/music-note cues
        val stripped = mutableListOf<TranscriptWord>()
        var openCloser: Char? = null
        var openSpanCount = 0

        for (w in words) {
            var token = w.word.trim()
            if (token.isEmpty()) continue

            if (openCloser != null) {
                val closeIdx = token.indexOf(openCloser)
                openSpanCount++
                if (closeIdx >= 0) {
                    token = token.substring(closeIdx + 1).trim()
                    openCloser = null
                    openSpanCount = 0
                } else if (openSpanCount >= 6) {
                    // Safety cap so a malformed unclosed bracket never swallows the whole clip
                    openCloser = null
                    openSpanCount = 0
                } else {
                    continue
                }
            }

            // Strip complete inline cues like (LAUGHS), [music], *sighs*, ♪, >>
            token = inlineCueRegex.replace(token, " ").trim()

            // Detect start of a multi-token cue like "(BELL" ... "RINGS)" or "[soft" ... "music]"
            val openerPair = listOf('(' to ')', '[' to ']', '*' to '*', '♪' to '♪')
                .firstOrNull { (op, _) -> token.contains(op) }
            if (openerPair != null) {
                val (op, cl) = openerPair
                val opIdx = token.indexOf(op)
                val before = token.substring(0, opIdx).trim()
                val afterOp = token.substring(opIdx + 1)
                val clIdx = afterOp.indexOf(cl)
                if (clIdx >= 0) {
                    token = (before + " " + afterOp.substring(clIdx + 1)).trim()
                } else {
                    openCloser = cl
                    openSpanCount = 1
                    token = before
                }
            }

            token = token.replace(">>", "").trim()
            // Remove leftover standalone punctuation or empty tokens
            val hasSpeakableChar = token.any { it.isLetterOrDigit() }
            if (!hasSpeakableChar) continue

            // Guard against stray single cue tokens stripped of brackets (rare edge case)
            val normSingle = normalizeForCompare(token)
            if (token.startsWith("(") || token.startsWith("[") || token.endsWith(")") || token.endsWith("]")) {
                if (normSingle in nonSpokenCueWords) continue
            }

            stripped.add(w.copy(word = token))
        }

        if (stripped.size <= 1) return stripped

        // Pass 2: remove consecutive duplicate single words & rolling duplicate n-grams (1..8 words within 4.5s)
        val out = mutableListOf<TranscriptWord>()
        val normOut = mutableListOf<String>()
        var i = 0
        while (i < stripped.size) {
            var skippedSpan = 0
            val maxK = minOf(8, out.size, stripped.size - i)
            for (k in maxK downTo 1) {
                val windowStart = stripped[i].start
                val prevWindowEnd = out[out.size - 1].end
                if (windowStart - prevWindowEnd > 4.5) continue
                var matches = true
                for (j in 0 until k) {
                    val prevNorm = normOut[normOut.size - k + j]
                    val currNorm = normalizeForCompare(stripped[i + j].word)
                    if (prevNorm.isEmpty() || prevNorm != currNorm) {
                        matches = false
                        break
                    }
                }
                if (matches) {
                    skippedSpan = k
                    break
                }
            }
            if (skippedSpan > 0) {
                i += skippedSpan
                continue
            }
            val w = stripped[i]
            out.add(w)
            normOut.add(normalizeForCompare(w.word))
            i++
        }
        return out
    }

    private fun normalizeForCompare(token: String): String {
        val sb = StringBuilder(token.length)
        for (ch in token) {
            if (ch.isLetterOrDigit() || ch == '\'' || ch == '’') {
                sb.append(if (ch == '’') '\'' else ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    private fun escapeAss(raw: String): String =
        raw.replace("\\", "\\\\").replace("{", "(").replace("}", ")")
}
