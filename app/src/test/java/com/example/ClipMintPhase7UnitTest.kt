package com.example

import com.example.core.boost.ClipBoostData
import com.example.core.boost.PlatformBoostPack
import com.example.core.media.TranscriptWord
import com.example.core.ranking.PromptParser
import com.example.core.render.AssCaptionGenerator
import com.example.core.render.AutoEditPlanner
import com.example.data.model.ClipEditOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ClipMintPhase7UnitTest {

    @Test
    fun promptParser_stripsCodeFencesAndExtractsJson() {
        val raw = "Here you go:\n```json\n{\"highlights\":[{\"title\":\"Test\"}]}\n```\nEnjoy!"
        val clean = PromptParser.stripCodeFences(raw)
        assertTrue(clean.startsWith("{"))
        assertTrue(clean.endsWith("}"))
        assertTrue(clean.contains("\"highlights\""))
    }

    @Test
    fun autoEditPlanner_detectsEmojiAndFillers() {
        assertEquals("🔥", AutoEditPlanner.emojiForWord("fire"))
        assertEquals("💰", AutoEditPlanner.emojiForWord("Money!"))
        assertNull(AutoEditPlanner.emojiForWord("the"))
        assertTrue(AutoEditPlanner.isFillerWord("um"))
        assertTrue(AutoEditPlanner.isFillerWord("uhh"))
    }

    @Test
    fun autoEditPlanner_cutsLongPausesAndBuildsPunchIns() {
        val words = listOf(
            TranscriptWord("Hello", 0.2, 0.6),
            TranscriptWord("world", 0.7, 1.1),
            TranscriptWord("um", 1.2, 1.4),
            TranscriptWord("next", 4.0, 4.5),
            TranscriptWord("line", 4.6, 5.2)
        )
        val segs = AutoEditPlanner.buildKeptSegments(
            words = words,
            clipStartSeconds = 0.0,
            clipDurationSeconds = 6.0,
            cutPauses = true,
            cutFillers = true
        )
        assertEquals(2, segs.size)

        val punchIns = AutoEditPlanner.buildPunchInWindows(20.0)
        assertTrue(punchIns.isNotEmpty())
        assertTrue(punchIns.all { it.endSec > it.startSec })
    }

    @Test
    fun assCaptionGenerator_formatsTimesAndAppliesOverridesAndEmoji() {
        assertEquals("0:01:05.50", AssCaptionGenerator.formatAssTime(65.5))
        val words = listOf(
            TranscriptWord("pure", 1.0, 1.4),
            TranscriptWord("fire", 1.5, 2.0)
        )
        val ass = AssCaptionGenerator.generateAss(
            words = words,
            clipStartSeconds = 0.0,
            clipDurationSeconds = 4.0,
            width = 1080,
            height = 1920,
            presetId = "bold",
            hookLine = "Watch this!",
            emojiEnabled = true,
            wordOverrides = mapOf(0 to "total"),
            reactionEmoji = "🔥"
        )
        assertTrue(ass.contains("Watch this!"))
        assertTrue(ass.contains("TOTAL"))
        assertTrue(ass.contains("FIRE"))
        assertTrue(ass.contains("🔥"))
        assertNotNull(AssCaptionGenerator.PRESETS["punch"])
    }

    @Test
    fun clipEditOptions_jsonRoundTrip() {
        val original = ClipEditOptions(
            trimStartSeconds = 2.5,
            trimEndSeconds = 28.0,
            captionPreset = "punch",
            cutPauses = true,
            punchIns = true,
            showEmojis = true,
            hookLine = "Wait for it",
            logoCorner = "bottom_left",
            wordOverrides = mapOf(1 to "ClipMint")
        )
        val decoded = ClipEditOptions.fromJson(original.toJson())
        assertEquals(2.5, decoded.trimStartSeconds ?: 0.0, 0.01)
        assertEquals("punch", decoded.captionPreset)
        assertTrue(decoded.cutPauses)
        assertTrue(decoded.punchIns)
        assertEquals("ClipMint", decoded.wordOverrides[1])
    }

    @Test
    fun clipBoostData_engagementAndRoundTrip() {
        val original = ClipBoostData(
            clipId = 7L,
            subject = "Insane clutch",
            youtubeShorts = PlatformBoostPack(
                title = "He really won that?!",
                hashtags = listOf("#shorts", "#gaming")
            ),
            postedPlatforms = setOf("youtube"),
            views = 1000,
            likes = 80,
            comments = 20
        )
        val decoded = ClipBoostData.fromJson(original.toJson())
        assertEquals(7L, decoded.clipId)
        assertEquals("He really won that?!", decoded.youtubeShorts.title)
        assertEquals(10.0, decoded.engagementRatePercent, 0.01)
        assertTrue("youtube" in decoded.postedPlatforms)
    }
}
