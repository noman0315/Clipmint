package com.example

import com.example.core.render.AutoReframePlanner
import com.example.core.render.ReframeKeyframe
import com.example.core.render.ReframeProfile
import com.example.core.render.TimeWindow
import com.example.data.model.ClipEditOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AutoReframePlannerUnitTest {

    @Test
    fun profiles_matchIrlPodcastAndStageComedyTuning() {
        assertEquals(ReframeProfile.IRL, ReframeProfile.fromId("irl"))
        assertEquals(ReframeProfile.PODCAST, ReframeProfile.fromId("podcast"))
        assertEquals(ReframeProfile.STAGE_COMEDY, ReframeProfile.fromId("stage_comedy"))
        assertEquals(ReframeProfile.PODCAST, ReframeProfile.fromContentKind("podcast"))
        assertEquals(ReframeProfile.STAGE_COMEDY, ReframeProfile.fromContentKind("comedy"))
        assertEquals(ReframeProfile.IRL, ReframeProfile.fromContentKind("irl"))

        // Podcast must be calmer than IRL and Stage Comedy
        assertTrue(ReframeProfile.PODCAST.deadZone > ReframeProfile.IRL.deadZone)
        assertTrue(ReframeProfile.PODCAST.maxSpeedPerSec < ReframeProfile.IRL.maxSpeedPerSec)
        assertTrue(ReframeProfile.STAGE_COMEDY.maxSpeedPerSec > ReframeProfile.IRL.maxSpeedPerSec)
    }

    @Test
    fun smoothTrack_followsWalkingPersonLeftToRightSmoothly() {
        val raw = listOf(
            0.0 to 0.20f,
            0.7 to 0.28f,
            1.4 to 0.36f,
            2.1 to 0.45f,
            2.8 to 0.56f,
            3.5 to 0.68f,
            4.2 to 0.78f
        )
        val track = AutoReframePlanner.smoothTrack(raw, ReframeProfile.IRL)
        assertTrue(track.size >= 3)
        assertTrue(track.last().centerXFraction > track.first().centerXFraction + 0.30f)
        for (i in 1 until track.size) {
            assertTrue("Track should move monotonically left->right", track[i].centerXFraction >= track[i - 1].centerXFraction - 0.001f)
            assertTrue(track[i].centerXFraction in 0f..1f)
        }
    }

    @Test
    fun smoothTrack_ignoresSmallHeadNodJitterInPodcastMode() {
        val raw = listOf(
            0.0 to 0.50f,
            1.0 to 0.54f,
            2.0 to 0.47f,
            3.0 to 0.55f,
            4.0 to 0.46f
        )
        val track = AutoReframePlanner.smoothTrack(raw, ReframeProfile.PODCAST)
        assertTrue(track.all { kotlin.math.abs(it.centerXFraction - 0.50f) < 0.001f })
    }

    @Test
    fun smoothTrack_holdsLastPositionWhenFaceBrieflyMissed() {
        val raw = listOf(
            0.0 to 0.72f,
            1.0 to null,
            2.0 to null,
            3.0 to 0.74f
        )
        val track = AutoReframePlanner.smoothTrack(raw, ReframeProfile.IRL, fallbackCenterX = 0.5f)
        assertTrue(track.all { it.centerXFraction >= 0.70f })
    }

    @Test
    fun smoothTrack_snapsCleanlyOnCameraCutJump() {
        val raw = listOf(
            0.0 to 0.18f,
            0.7 to 0.19f,
            1.4 to 0.82f,
            2.1 to 0.83f
        )
        val track = AutoReframePlanner.smoothTrack(raw, ReframeProfile.STAGE_COMEDY)
        val afterCut = track.firstOrNull { it.timeSec >= 1.4 }
        assertTrue(afterCut != null && afterCut.centerXFraction >= 0.80f)
    }

    @Test
    fun selectPrimaryFaceX_prefersContinuityOverBackgroundPasserBy() {
        // Previous main speaker on right (0.76), slightly larger face on left (0.15) should not steal lock easily
        val chosen = AutoReframePlanner.selectPrimaryFaceX(
            candidates = listOf(
                0.76f to 0.09f,
                0.15f to 0.11f
            ),
            lastCenterX = 0.75f
        )
        assertEquals(0.76f, chosen!!, 0.001f)
    }

    @Test
    fun buildCropFilter_emitsDynamicQuotedExpressionWhenMovingAndStaticWhenFlat() {
        val moving = listOf(
            ReframeKeyframe(0.0, 0.22f),
            ReframeKeyframe(2.0, 0.50f),
            ReframeKeyframe(4.0, 0.78f)
        )
        val dynamicFilter = AutoReframePlanner.buildCropFilter(1080, 1920, 0.5f, moving)
        assertTrue(dynamicFilter.startsWith("crop=1080:1920:'(iw-1080)*if(lt(t,"))
        assertTrue(dynamicFilter.endsWith(")':(ih-1920)/2"))

        val flat = listOf(
            ReframeKeyframe(0.0, 0.50f),
            ReframeKeyframe(3.0, 0.505f)
        )
        val staticFilter = AutoReframePlanner.buildCropFilter(1080, 1920, 0.5f, flat)
        assertFalse(staticFilter.contains("if(lt(t,"))
        assertEquals("crop=1080:1920:(iw-1080)*0.500:(ih-1920)/2", staticFilter)
    }

    @Test
    fun remapTrackForSegments_shiftsTimestampsAfterPauseCut() {
        val track = listOf(
            ReframeKeyframe(0.0, 0.20f),
            ReframeKeyframe(4.0, 0.60f),
            ReframeKeyframe(8.0, 0.80f)
        )
        // Cut out [2.0..4.0]
        val kept = listOf(TimeWindow(0.0, 2.0), TimeWindow(4.0, 8.0))
        val remapped = AutoReframePlanner.remapTrackForSegments(track, kept)
        assertEquals(0.0, remapped.first().timeSec, 0.01)
        assertEquals(6.0, remapped.last().timeSec, 0.01)
        assertEquals(0.20f, remapped.first().centerXFraction, 0.02f)
        assertEquals(0.80f, remapped.last().centerXFraction, 0.02f)
    }

    @Test
    fun computeSampleTimestamps_staysBoundedInCoolMode() {
        val times = AutoReframePlanner.computeSampleTimestamps(
            durationSec = 90.0,
            profile = ReframeProfile.STAGE_COMEDY,
            coolRenderMode = true
        )
        assertTrue(times.size in 5..22)
        assertTrue(times.first() > 0.0 && times.last() < 90.0)
    }

    @Test
    fun clipEditOptions_roundTripsReframeProfile() {
        val opts = ClipEditOptions(layoutMode = "reframe", reframeProfile = "stage_comedy")
        val restored = ClipEditOptions.fromJson(opts.toJson())
        assertEquals("reframe", restored.layoutMode)
        assertEquals("stage_comedy", restored.reframeProfile)
    }
}
