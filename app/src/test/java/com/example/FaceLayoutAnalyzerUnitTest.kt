package com.example

import com.example.core.render.FaceLayoutAnalyzer
import com.example.core.render.NormRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceLayoutAnalyzerUnitTest {

    private val cornerCamBox = NormRect(left = 0.70f, top = 0.05f, width = 0.25f, height = 0.25f)

    @Test
    fun isPortraitOrSquareSource_handlesRotationAndSquare() {
        assertTrue(FaceLayoutAnalyzer.isPortraitOrSquareSource(1080, 1920, 0))
        assertTrue(FaceLayoutAnalyzer.isPortraitOrSquareSource(1080, 1080, 0))
        assertTrue(FaceLayoutAnalyzer.isPortraitOrSquareSource(1920, 1080, 90))
        assertTrue(FaceLayoutAnalyzer.isPortraitOrSquareSource(1920, 1080, 270))
        assertFalse(FaceLayoutAnalyzer.isPortraitOrSquareSource(1920, 1080, 0))
        assertFalse(FaceLayoutAnalyzer.isPortraitOrSquareSource(1080, 1920, 90))
    }

    @Test
    fun isWideOutputAspect_identifiesLandscapeRatiosOnly() {
        assertTrue(FaceLayoutAnalyzer.isWideOutputAspect("16:9"))
        assertTrue(FaceLayoutAnalyzer.isWideOutputAspect("16x9"))
        assertFalse(FaceLayoutAnalyzer.isWideOutputAspect("9:16"))
        assertFalse(FaceLayoutAnalyzer.isWideOutputAspect("1:1"))
        assertFalse(FaceLayoutAnalyzer.isWideOutputAspect("4:5"))
        assertFalse(FaceLayoutAnalyzer.isWideOutputAspect("unknown"))
    }

    @Test
    fun resolveLayoutPlan_neverAutoSplitsWideOutput() {
        val plan = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "16:9",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.82f, 0.83f),
            centersY = listOf(0.18f, 0.19f),
            cornerBoxes = listOf(cornerCamBox)
        )
        assertEquals("facetrack", plan.layoutMode)
        assertNull(plan.webcamBoxNorm)
    }

    @Test
    fun resolveLayoutPlan_neverAutoSplitsPortraitOrSquareSource() {
        val plan = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = true,
            hasCustomWebcamBox = false,
            centersX = listOf(0.80f),
            centersY = listOf(0.20f),
            cornerBoxes = listOf(cornerCamBox)
        )
        assertEquals("facetrack", plan.layoutMode)
        assertNull(plan.webcamBoxNorm)
    }

    @Test
    fun resolveLayoutPlan_stackedOnWideOnlyWithCustomWebcamBox() {
        val withoutCustom = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "stacked",
            outputAspectRatio = "16:9",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.82f),
            centersY = listOf(0.18f),
            cornerBoxes = listOf(cornerCamBox)
        )
        assertEquals("facetrack", withoutCustom.layoutMode)

        val withCustom = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "stacked",
            outputAspectRatio = "16:9",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = true,
            centersX = listOf(0.82f),
            centersY = listOf(0.18f),
            cornerBoxes = listOf(cornerCamBox)
        )
        assertEquals("stacked", withCustom.layoutMode)
        assertNotNull(withCustom.webcamBoxNorm)
    }

    @Test
    fun resolveLayoutPlan_keepsAutoSplitForLandscapeStreamToVertical() {
        val plan = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.82f, 0.81f),
            centersY = listOf(0.18f, 0.19f),
            cornerBoxes = listOf(cornerCamBox)
        )
        assertEquals("stacked", plan.layoutMode)
        assertNotNull(plan.webcamBoxNorm)
    }

    @Test
    fun resolveLayoutPlan_stackedDoesNotForceSplitOnCenteredTalkingHead() {
        val plan = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "stacked",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = listOf(0.50f, 0.49f, 0.51f),
            centersY = listOf(0.46f, 0.45f, 0.47f),
            cornerBoxes = emptyList()
        )
        assertEquals("facetrack", plan.layoutMode)
        assertNull(plan.webcamBoxNorm)
    }

    @Test
    fun resolveLayoutPlan_returnsCenterWhenNoFacesDetected() {
        val plan = FaceLayoutAnalyzer.resolveLayoutPlan(
            requestedMode = "auto",
            outputAspectRatio = "9:16",
            isSourcePortraitOrSquare = false,
            hasCustomWebcamBox = false,
            centersX = emptyList(),
            centersY = emptyList(),
            cornerBoxes = emptyList()
        )
        assertEquals("center", plan.layoutMode)
        assertEquals(0, plan.facesDetected)
    }
}
