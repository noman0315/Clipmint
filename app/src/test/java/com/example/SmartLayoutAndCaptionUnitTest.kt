package com.example

import com.example.core.media.TranscriptWord
import com.example.core.render.AssCaptionGenerator
import com.example.core.render.ClipBoundarySnapper
import com.example.core.render.ClipRenderer
import com.example.core.render.FaceLayoutAnalyzer
import com.example.core.render.FaceLayoutPlan
import com.example.core.render.NormRect
import com.example.data.model.ClipEditOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SmartLayoutAndCaptionUnitTest {

    private fun buildGridLuminance(width: Int, height: Int, cols: Int, rows: Int): FloatArray {
        val luma = FloatArray(width * height) { 0.62f }
        // Paint slight tile variation so image isn't flat
        for (y in 0 until height) {
            for (x in 0 until width) {
                val cellX = (x * cols) / width
                val cellY = (y * rows) / height
                luma[y * width + x] = 0.42f + ((cellX + cellY) % 3) * 0.14f
            }
        }
        // Paint crisp dark separator lines between tiles
        for (c in 1 until cols) {
            val sx = (c * width) / cols
            for (y in 0 until height) {
                luma[y * width + sx] = 0.04f
                if (sx + 1 < width) luma[y * width + sx + 1] = 0.04f
            }
        }
        for (r in 1 until rows) {
            val sy = (r * height) / rows
            for (x in 0 until width) {
                luma[sy * width + x] = 0.04f
                if (sy + 1 < height) luma[(sy + 1) * width + x] = 0.04f
            }
        }
        return luma
    }

    @Test
    fun detectTileGridFromLuminance_detectsZoomCallGridAndRejectsPlainScene() {
        val grid3x3 = buildGridLuminance(96, 54, cols = 3, rows = 3)
        assertTrue(FaceLayoutAnalyzer.detectTileGridFromLuminance(grid3x3, 96, 54))

        val solidBlack = FloatArray(96 * 54) { 0.02f }
        assertFalse(FaceLayoutAnalyzer.detectTileGridFromLuminance(solidBlack, 96, 54))

        val plainGradient = FloatArray(96 * 54) { idx ->
            val x = idx % 96
            (x / 95f) * 0.8f + 0.1f
        }
        assertFalse(FaceLayoutAnalyzer.detectTileGridFromLuminance(plainGradient, 96, 54))
    }

    @Test
    fun resolveLayoutPlan_detectsGridFromFaceCountAndTileLines() {
        val byFaceCount = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.2f, 0.5f, 0.8f, 0.3f, 0.7f, 0.4f),
            centersY = listOf(0.2f, 0.2f, 0.5f, 0.8f, 0.8f, 0.5f),
            cornerBoxes = listOf(NormRect(0.05f, 0.05f, 0.22f, 0.22f)),
            facesPerFrame = listOf(8, 9, 8, 7, 9, 8),
            gridFramesDetected = 0
        )
        assertEquals("grid", byFaceCount.layoutMode)
        assertNull(byFaceCount.webcamBoxNorm)

        val byTileLines = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.5f, 0.4f),
            centersY = listOf(0.5f, 0.5f),
            cornerBoxes = emptyList(),
            facesPerFrame = listOf(2, 1, 2, 0, 1, 2),
            gridFramesDetected = 4
        )
        assertEquals("grid", byTileLines.layoutMode)
    }

    @Test
    fun resolveLayoutPlan_unstablesCornerFaceDoesNotLockStacked() {
        val jumpingBoxes = listOf(
            NormRect(0.05f, 0.05f, 0.2f, 0.2f),
            NormRect(0.75f, 0.65f, 0.2f, 0.2f),
            NormRect(0.10f, 0.70f, 0.2f, 0.2f)
        )
        val plan = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.15f, 0.85f, 0.20f),
            centersY = listOf(0.15f, 0.75f, 0.80f),
            cornerBoxes = jumpingBoxes,
            facesPerFrame = listOf(1, 1, 1)
        )
        assertEquals("facetrack", plan.layoutMode)
        assertNull(plan.webcamBoxNorm)
    }

    @Test
    fun resolveLayoutPlan_manualGridAndCenterOverridesAlwaysWin() {
        val manualGrid = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "grid",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.5f),
            centersY = listOf(0.5f),
            cornerBoxes = emptyList()
        )
        assertEquals("grid", manualGrid.layoutMode)

        val manualCenter = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "center",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.5f),
            centersY = listOf(0.5f),
            cornerBoxes = emptyList()
        )
        assertEquals("center", manualCenter.layoutMode)
    }

    @Test
    fun displayLabelForMode_returnsUserFriendlyLabels() {
        assertEquals("Gameplay + Facecam", FaceLayoutAnalyzer.displayLabelForMode("stacked"))
        assertEquals("Grid / Call", FaceLayoutAnalyzer.displayLabelForMode("grid"))
        assertEquals("Single Speaker", FaceLayoutAnalyzer.displayLabelForMode("reframe"))
        assertEquals("Single Speaker", FaceLayoutAnalyzer.displayLabelForMode("facetrack"))
        assertEquals("Gameplay Only", FaceLayoutAnalyzer.displayLabelForMode("center"))
    }

    @Test
    fun clipRenderer_gridLayoutUsesBlurFillWithoutCropOrZoom() {
        val args = ClipRenderer.buildEnhancedFfmpegArgsFromFiles(
            sourceFile = File("/tmp/source.mp4"),
            outFile = File("/tmp/out.mp4"),
            startSeconds = 10.0,
            rawDuration = 20.0,
            effectiveDuration = 20.0,
            outW = 720,
            outH = 1280,
            layoutPlan = FaceLayoutPlan(layoutMode = "grid"),
            assFile = null,
            fontsDir = File("/tmp/fonts"),
            encoder = "libx264",
            opts = ClipEditOptions(layoutMode = "grid", punchIns = false, replayOpener = false),
            sourceHasAudio = true,
            musicFile = null,
            logoFile = null,
            reactionFile = null,
            bRollFile = null,
            useReplayOpener = false,
            openerPeakStartSec = 0.0,
            bigMomentStartSec = 5.0,
            keptSegments = emptyList(),
            punchInWindows = emptyList(),
            sfxFiles = emptyList(),
            renderThreads = 2
        )
        val filterIdx = args.indexOf("-filter_complex")
        assertTrue(filterIdx >= 0)
        val fc = args[filterIdx + 1]
        assertTrue(fc.contains("boxblur=8:2"))
        assertTrue(fc.contains("force_original_aspect_ratio=decrease"))
        assertTrue(fc.contains("overlay=(W-w)/2:(H-h)/2"))
        assertFalse(fc.contains("vpunch"))
        assertFalse(fc.contains("concat=n=2"))
    }

    @Test
    fun assCaptionGenerator_stripsNonSpokenCuesDeduplicatesRepeatsAndCapsTo4Words() {
        val words = listOf(
            TranscriptWord("(LAUGHS)", 0.1, 0.4),
            TranscriptWord("WHY", 0.5, 0.7),
            TranscriptWord("I", 0.7, 0.8),
            TranscriptWord("SHOULD'VE", 0.8, 1.1),
            TranscriptWord("WHY", 1.15, 1.3),
            TranscriptWord("I", 1.3, 1.4),
            TranscriptWord("SHOULD'VE", 1.4, 1.7),
            TranscriptWord("(BELL", 1.8, 1.9),
            TranscriptWord("RINGS)", 1.9, 2.1),
            TranscriptWord("[music]", 2.2, 2.5),
            TranscriptWord("♪", 2.5, 2.6),
            TranscriptWord("TESTED", 2.7, 3.0),
            TranscriptWord("THIS", 3.0, 3.2),
            TranscriptWord("CLIP", 3.2, 3.5),
            TranscriptWord("NOW", 3.5, 3.8),
            TranscriptWord("BRO", 3.8, 4.1)
        )
        val cleaned = AssCaptionGenerator.sanitizeAndDedupeWords(words)
        val text = cleaned.joinToString(" ") { it.word }
        assertEquals("WHY I SHOULD'VE TESTED THIS CLIP NOW BRO", text)

        val ass = AssCaptionGenerator.generateAss(
            words = words,
            clipStartSeconds = 0.0,
            clipDurationSeconds = 5.0,
            width = 1080,
            height = 1920,
            presetId = "clean",
            sizeId = "s",
            emojiEnabled = false,
            hookLine = null,
            persistentTitle = null,
            customTextOverlay = null,
            reactionEmoji = ""
        )
        assertTrue(ass.contains("WrapStyle: 0"))
        assertTrue(ass.contains(",5,86,86,0,1")) // >= 8% horizontal margin on 1080px width
        assertFalse(ass.contains("LAUGHS"))
        assertFalse(ass.contains("BELL"))
        assertFalse(ass.contains("RINGS"))
        assertFalse(ass.contains("music", ignoreCase = true))
        // Single caption track only: only Dialogue: 0 lines
        val dialogueLines = ass.lines().filter { it.startsWith("Dialogue:") }
        assertTrue(dialogueLines.isNotEmpty())
        assertTrue(dialogueLines.all { it.startsWith("Dialogue: 0,") })
        // Each dialogue event contains at most 4 plain words
        for (line in dialogueLines) {
            val payload = line.substringAfter(",,")
                .replace(Regex("""\{[^}]*}"""), "")
                .trim()
            val wc = payload.split(Regex("\\s+")).filter { it.isNotBlank() }.size
            assertTrue("Expected <= 4 words but got $wc in '$payload'", wc <= 4)
        }
    }

    @Test
    fun clipBoundarySnapper_extendsOrStepsBackToCompleteSentenceAndAvoidsMidWordCut() {
        val words = listOf(
            TranscriptWord("First", 0.0, 0.4),
            TranscriptWord("thought", 0.4, 0.8),
            TranscriptWord("ends", 0.8, 1.1),
            TranscriptWord("here.", 1.1, 1.5),
            TranscriptWord("And", 1.8, 2.0),
            TranscriptWord("then", 2.0, 2.3),
            TranscriptWord("my,", 2.3, 2.6),
            TranscriptWord("these", 2.6, 2.9),
            TranscriptWord("things", 2.9, 3.3),
            TranscriptWord("really", 3.3, 3.7),
            TranscriptWord("work.", 3.7, 4.1)
        )
        // Finishing takes +0.8s (<= 2.0s) -> extends past "work."
        val extended = ClipBoundarySnapper.snapEndToSentence(
            words = words,
            clipStartSeconds = 0.0,
            requestedEndSeconds = 3.3,
            sourceDurationSeconds = 10.0
        )
        assertTrue("Expected extended past 4.1s, got $extended", extended >= 4.1 && extended <= 4.35)

        // Next sentence end is > 2.0s away -> steps back to "here."
        val longBase = listOf(
            TranscriptWord("Intro", 0.0, 1.0),
            TranscriptWord("goes", 1.0, 2.0),
            TranscriptWord("on", 2.0, 3.0),
            TranscriptWord("until", 3.0, 4.0),
            TranscriptWord("here.", 4.0, 5.0),
            TranscriptWord("Then", 5.2, 5.8),
            TranscriptWord("next", 5.8, 6.4),
            TranscriptWord("sentence", 6.4, 7.2),
            TranscriptWord("takes", 7.2, 8.0),
            TranscriptWord("more", 8.0, 8.8),
            TranscriptWord("than", 8.8, 9.6),
            TranscriptWord("two", 9.6, 10.4),
            TranscriptWord("seconds.", 10.4, 11.2)
        )
        val steppedBack = ClipBoundarySnapper.snapEndToSentence(
            words = longBase,
            clipStartSeconds = 0.0,
            requestedEndSeconds = 7.3,
            sourceDurationSeconds = 20.0
        )
        assertTrue("Expected step back near 5.15s, got $steppedBack", steppedBack in 5.0..5.3)

        // No punctuation: must not cut mid-word
        val noPunct = listOf(
            TranscriptWord("hello", 0.0, 1.0),
            TranscriptWord("supercalifragilistic", 1.0, 2.4)
        )
        val wordSafe = ClipBoundarySnapper.snapEndToSentence(
            words = noPunct,
            clipStartSeconds = 0.0,
            requestedEndSeconds = 1.9,
            sourceDurationSeconds = 5.0
        )
        assertTrue("Expected past end of word (2.4s), got $wordSafe", wordSafe >= 2.4)
    }
}
