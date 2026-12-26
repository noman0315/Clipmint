package com.example

import com.example.core.render.ThermalGuard
import com.example.core.render.ThermalLevel
import com.example.core.render.ThermalSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalGuardUnitTest {

    @Test
    fun classifyLevel_respectsTemperaturePowerStatusAndRam() {
        assertEquals(
            ThermalLevel.COOL,
            ThermalGuard.classifyLevel(
                batteryTempC = 32.0f,
                powerThermalStatus = 0,
                isLowMemory = false,
                availableRamMb = 1800L
            )
        )
        assertEquals(
            ThermalLevel.WARM,
            ThermalGuard.classifyLevel(
                batteryTempC = 37.0f,
                powerThermalStatus = 0,
                isLowMemory = false,
                availableRamMb = 1500L
            )
        )
        assertEquals(
            ThermalLevel.WARM,
            ThermalGuard.classifyLevel(
                batteryTempC = 31.0f,
                powerThermalStatus = 0,
                isLowMemory = false,
                availableRamMb = 800L
            )
        )
        assertEquals(
            ThermalLevel.HOT,
            ThermalGuard.classifyLevel(
                batteryTempC = 40.0f,
                powerThermalStatus = 0,
                isLowMemory = false,
                availableRamMb = 1500L
            )
        )
        assertEquals(
            ThermalLevel.HOT,
            ThermalGuard.classifyLevel(
                batteryTempC = 32.0f,
                powerThermalStatus = 2,
                isLowMemory = false,
                availableRamMb = 1500L
            )
        )
        assertEquals(
            ThermalLevel.HOT,
            ThermalGuard.classifyLevel(
                batteryTempC = 32.0f,
                powerThermalStatus = 0,
                isLowMemory = false,
                availableRamMb = 500L
            )
        )
        assertEquals(
            ThermalLevel.CRITICAL,
            ThermalGuard.classifyLevel(
                batteryTempC = 43.5f,
                powerThermalStatus = 0,
                isLowMemory = false,
                availableRamMb = 1500L
            )
        )
        assertEquals(
            ThermalLevel.CRITICAL,
            ThermalGuard.classifyLevel(
                batteryTempC = 35.0f,
                powerThermalStatus = 3,
                isLowMemory = false,
                availableRamMb = 1500L
            )
        )
        assertEquals(
            ThermalLevel.CRITICAL,
            ThermalGuard.classifyLevel(
                batteryTempC = 35.0f,
                powerThermalStatus = 0,
                isLowMemory = true,
                availableRamMb = 300L
            )
        )
    }

    @Test
    fun recommendRenderThreads_capsToTwoInCoolModeAndOneWhenHot() {
        assertEquals(1, ThermalGuard.recommendRenderThreads(availableCores = 2, level = ThermalLevel.COOL, coolModeEnabled = true))
        assertEquals(2, ThermalGuard.recommendRenderThreads(availableCores = 4, level = ThermalLevel.COOL, coolModeEnabled = true))
        assertEquals(2, ThermalGuard.recommendRenderThreads(availableCores = 8, level = ThermalLevel.COOL, coolModeEnabled = true))
        assertEquals(4, ThermalGuard.recommendRenderThreads(availableCores = 8, level = ThermalLevel.COOL, coolModeEnabled = false))
        assertEquals(1, ThermalGuard.recommendRenderThreads(availableCores = 8, level = ThermalLevel.HOT, coolModeEnabled = true))
        assertEquals(1, ThermalGuard.recommendRenderThreads(availableCores = 8, level = ThermalLevel.CRITICAL, coolModeEnabled = false))
    }

    @Test
    fun shouldForce720p_triggersOnHeatLowFreeRamAndBudgetDevices() {
        assertFalse(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.COOL,
                availableRamMb = 2200L,
                totalRamMb = 8192L,
                coolModeEnabled = true
            )
        )
        assertTrue(
            ThermalGuard.shouldForce720p(
                requested720p = true,
                level = ThermalLevel.COOL,
                availableRamMb = 3000L,
                totalRamMb = 8192L,
                coolModeEnabled = false
            )
        )
        assertTrue(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.HOT,
                availableRamMb = 2200L,
                totalRamMb = 8192L,
                coolModeEnabled = false
            )
        )
        assertTrue(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.COOL,
                availableRamMb = 750L,
                totalRamMb = 8192L,
                coolModeEnabled = false
            )
        )
        assertTrue(
            ThermalGuard.shouldForce720p(
                requested720p = false,
                level = ThermalLevel.COOL,
                availableRamMb = 1800L,
                totalRamMb = 4096L,
                coolModeEnabled = true
            )
        )
    }

    @Test
    fun recommendedCooldownMs_increasesWithHeatLevel() {
        val cool = ThermalGuard.recommendedCooldownMs(ThermalLevel.COOL, coolModeEnabled = true)
        val warm = ThermalGuard.recommendedCooldownMs(ThermalLevel.WARM, coolModeEnabled = true)
        val hot = ThermalGuard.recommendedCooldownMs(ThermalLevel.HOT, coolModeEnabled = true)
        val critical = ThermalGuard.recommendedCooldownMs(ThermalLevel.CRITICAL, coolModeEnabled = true)
        assertTrue(cool < warm)
        assertTrue(warm < hot)
        assertTrue(hot < critical)
    }

    @Test
    fun buildThreadAndEncoderSafetyArgs_enforceLowCpuAndLowRamFlags() {
        val threadArgs = ThermalGuard.buildThreadArgs(threads = 2)
        assertEquals(
            listOf("-threads", "2", "-filter_threads", "1", "-filter_complex_threads", "1"),
            threadArgs
        )

        val x264Args = ThermalGuard.buildEncoderSafetyArgs("libx264", threads = 2)
        assertTrue(x264Args.contains("rc-lookahead=8:sync-lookahead=0:ref=1:bframes=0:threads=2"))
        assertTrue(x264Args.contains("-max_muxing_queue_size"))
        assertTrue(x264Args.contains("512"))

        val mpeg4Args = ThermalGuard.buildEncoderSafetyArgs("mpeg4", threads = 2)
        assertTrue(mpeg4Args.contains("-max_muxing_queue_size"))
        assertTrue(mpeg4Args.contains("512"))

        val mcArgs = ThermalGuard.buildEncoderSafetyArgs("h264_mediacodec", threads = 2)
        assertEquals(listOf("-max_muxing_queue_size", "512"), mcArgs)
    }

    @Test
    fun snapshotSummary_formatsTemperatureAndRam() {
        val snap = ThermalSnapshot(
            level = ThermalLevel.WARM,
            batteryTempC = 37.4f,
            availableRamMb = 840L
        )
        assertEquals("37.4°C", snap.tempLabel)
        assertEquals("Warm • 37.4°C • 840 MB RAM free", snap.summary)
    }
}
