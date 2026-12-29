package com.example

import com.example.core.render.ClipRenderer
import com.example.core.render.FaceLayoutPlan
import com.example.core.render.NormRect
import com.example.core.render.ReframeKeyframe
import com.example.core.render.SfxCue
import com.example.core.render.ThermalGuard
import com.example.core.render.ThermalLevel
import com.example.core.render.TimeWindow
import com.example.data.model.ClipEditOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ClipRendererSafetyUnitTest {

    private fun extractFilterComplex(args: List<String>): String {
        val idx = args.indexOf("-filter_complex")
        assertTrue("Expected -filter_complex in args", idx >= 0 && idx + 1 < args.size)
        return args[idx + 1]
    }

    private fun extractInputBlocks(args: List<String>): List<String> {
        val joined = args.joinToString(" ")
        return Regex("""-i\s+\S+""").findAll(joined).map { it.value }.toList()
    }

    private fun collectOutputLabels(filterComplex: String): List<String> {
        // Every filter chain ends with one or more [label] outputs before ';' or end of string
        val labels = mutableListOf<String>()
        filterComplex.split(';').forEach { chain ->
            val m = Regex("""(\[[a-zA-Z0-9_]+\])+$""").find(chain.trim())
            if (m != null) {
                Regex("""\[([a-zA-Z0-9_]+)\]""").findAll(m.value).forEach { lm ->
                    labels.add(lm.groupValues[1])
                }
            }
        }
        return labels
    }

    @Test
    fun replayOpener_usesSeparateDemuxerInput_neverSingleStreamSplitTrimConcat() {
        val source = File("/tmp/source_test.mp4")
        val out = File("/tmp/out_test.mp4")
        val music = File("/tmp/music.mp3")
        val logo = File("/tmp/logo.png")
        val sfxList = listOf(
            SfxCue(0.0, "whoosh") to File("/tmp/sfx0.wav"),
            SfxCue(2.0, "whoosh") to File("/tmp/sfx1.wav"),
            SfxCue(8.5, "pop") to File("/tmp/sfx2.wav"),
            SfxCue(14.0, "whoosh") to File("/tmp/sfx3.wav"),
            SfxCue(21.0, "ding") to File("/tmp/sfx4.wav"),
            SfxCue(25.0, "pop") to File("/tmp/sfx5_extra_should_cap.wav")
        )
        val args = ClipRenderer.buildEnhancedFfmpegArgsFromFiles(
            sourceFile = source,
            outFile = out,
            startSeconds = 100.0,
            rawDuration = 40.0,
            effectiveDuration = 34.0,
            outW = 720,
            outH = 1280,
            layoutPlan = FaceLayoutPlan(
                layoutMode = "reframe",
                cropCenterXFraction = 0.5f,
                reframeTrack = listOf(
                    ReframeKeyframe(0.0, 0.25f),
                    ReframeKeyframe(20.0, 0.72f),
                    ReframeKeyframe(40.0, 0.45f)
                ),
                reframeProfileUsed = "irl"
            ),
            assFile = null,
            fontsDir = File("/tmp/fonts"),
            encoder = "libx264",
            opts = ClipEditOptions(
                replayOpener = true,
                punchIns = true,
                addSfx = true,
                cutPauses = true,
                musicLevel = "low",
                duckMusic = true,
                voiceBoostLevel = "little",
                logoCorner = "top_right"
            ),
            sourceHasAudio = true,
            musicFile = music,
            logoFile = logo,
            reactionFile = null,
            bRollFile = null,
            useReplayOpener = true,
            openerPeakStartSec = 26.5, // raw timeline offset inside clip
            bigMomentStartSec = 26.5,
            keptSegments = listOf(
                TimeWindow(0.0, 12.0),
                TimeWindow(14.0, 28.0),
                TimeWindow(32.0, 40.0)
            ),
            punchInWindows = listOf(
                TimeWindow(5.0, 7.0),
                TimeWindow(16.0, 18.0)
            ),
            sfxFiles = sfxList,
            renderThreads = 2
        )

        val fc = extractFilterComplex(args)
        val cmdStr = args.joinToString(" ")

        // CRITICAL: Must NEVER contain the old multi-GB RAM explosion pattern
        assertFalse("Must not split main video for replay opener", fc.contains("vop_src"))
        assertFalse("Must not asplit main audio for replay opener", fc.contains("aop_src"))
        assertFalse("Must not trim main stream by peakStart", fc.contains("trim=start="))
        assertFalse("Must not multi-reference [0:v]trim", fc.contains("[0:v]trim="))
        assertFalse("Must not multi-reference [0:a]atrim", fc.contains("[0:a]atrim="))

        // Must use a separate demuxer-seeked -ss 126.500 -t 2.000 -i source_test.mp4 input
        assertTrue(
            "Expected separate demuxer-seeked opener input at 126.500s, got: $cmdStr",
            cmdStr.contains("-ss 126.500 -t 2.000 -i /tmp/source_test.mp4")
        )

        // Single-stream select/aselect pause cuts
        assertTrue("Expected single-stream select for keptSegments", fc.contains("select='between(t,"))
        assertTrue("Expected single-stream aselect for keptSegments", fc.contains("aselect='between(t,"))

        // Safety flags
        assertEquals("-nostdin", args.first())
        assertTrue(cmdStr.contains("-filter_threads 1"))
        assertTrue(cmdStr.contains("-filter_complex_threads 1"))
        assertTrue(cmdStr.contains("-max_muxing_queue_size 512"))

        // SFX capped to 5 inputs, normalized and delayed cleanly
        assertFalse("6th SFX input must be dropped defensively", cmdStr.contains("sfx5_extra_should_cap.wav"))
        assertTrue(fc.contains("amix=inputs=7:duration=first:dropout_transition=0:normalize=0[aout]"))

        // Music bounded to effectiveDuration + opener (34 + 2 + 1 = 37s)
        assertTrue(
            "Expected music -t 37.000 to cover opener + main, got: $cmdStr",
            cmdStr.contains("-stream_loop -1 -t 37.000 -i /tmp/music.mp3")
        )

        // Logo applied AFTER opener concat so branding is visible from frame 0
        val concatPos = fc.indexOf("concat=n=2:v=1:a=1[vrep][arep]")
        val logoPos = fc.indexOf("[vrep][vlogo]overlay=")
        assertTrue("Expected opener concat before logo overlay", concatPos in 0 until logoPos)

        // No duplicate filtergraph output labels
        val outputs = collectOutputLabels(fc)
        assertEquals(
            "Duplicate filtergraph output labels found: $outputs",
            outputs.size,
            outputs.toSet().size
        )

        // Sanity: 1 main + 1 opener + 1 logo + 1 music + 5 sfx = 9 inputs total
        assertEquals(9, extractInputBlocks(args).size)
    }

    @Test
    fun stackedLayoutWithReplayOpener_hasUniqueLabelsAndSafeFraming() {
        val args = ClipRenderer.buildEnhancedFfmpegArgsFromFiles(
            sourceFile = File("/tmp/stream.mp4"),
            outFile = File("/tmp/stream_out.mp4"),
            startSeconds = 12.0,
            rawDuration = 30.0,
            effectiveDuration = 30.0,
            outW = 720,
            outH = 1280,
            layoutPlan = FaceLayoutPlan(
                layoutMode = "stacked",
                webcamBoxNorm = NormRect(0.68f, 0.05f, 0.28f, 0.28f)
            ),
            assFile = null,
            fontsDir = File("/tmp/fonts"),
            encoder = "h264_mediacodec",
            opts = ClipEditOptions(replayOpener = true, punchIns = true, addSfx = true),
            sourceHasAudio = true,
            musicFile = null,
            logoFile = null,
            reactionFile = null,
            bRollFile = null,
            useReplayOpener = true,
            openerPeakStartSec = 21.0,
            bigMomentStartSec = 21.0,
            keptSegments = emptyList(),
            punchInWindows = listOf(TimeWindow(10.0, 12.0)),
            sfxFiles = listOf(SfxCue(0.0, "whoosh") to File("/tmp/whoosh.wav")),
            renderThreads = 2
        )

        val fc = extractFilterComplex(args)
        assertTrue(fc.contains("[cam][game]vstack=inputs=2"))
        assertTrue(fc.contains("[cam_op][game_op]vstack=inputs=2"))
        assertTrue(fc.contains("[vop][aop][vmain2][amain2]concat=n=2:v=1:a=1[vrep][arep]"))

        val outputs = collectOutputLabels(fc)
        assertEquals(
            "Duplicate filtergraph output labels in stacked+opener: $outputs",
            outputs.size,
            outputs.toSet().size
        )
    }

    @Test
    fun thermalGuard_forces720pAt1139MbFreeRamInCoolMode() {
        assertTrue(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.COOL,
                availableRamMb = 1139L,
                totalRamMb = 6144L,
                coolModeEnabled = true
            )
        )
        assertTrue(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.COOL,
                availableRamMb = 1000L,
                totalRamMb = 8192L,
                coolModeEnabled = false
            )
        )
        assertFalse(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.COOL,
                availableRamMb = 2200L,
                totalRamMb = 8192L,
                coolModeEnabled = true
            )
        )
    }
}
