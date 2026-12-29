package com.example.core.render

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import kotlinx.coroutines.delay
import java.util.Locale

enum class ThermalLevel(val label: String) {
    COOL("Cool"),
    WARM("Warm"),
    HOT("Hot — cooling"),
    CRITICAL("Too hot — paused")
}

data class ThermalSnapshot(
    val level: ThermalLevel = ThermalLevel.COOL,
    val batteryTempC: Float? = null,
    val powerThermalStatus: Int = 0,
    val availableRamMb: Long = 0L,
    val totalRamMb: Long = 0L,
    val isLowMemory: Boolean = false
) {
    val tempLabel: String
        get() = batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "N/A"

    val summary: String
        get() = buildString {
            append(level.label)
            if (batteryTempC != null) append(" • $tempLabel")
            if (availableRamMb > 0L) append(" • ${availableRamMb} MB RAM free")
        }
}

/**
 * Monitors real device temperature (PowerManager thermal status + battery temperature)
 * and available RAM to protect phones from overheating or Low-Memory-Killer crashes
 * during multi-clip FFmpeg rendering.
 */
object ThermalGuard {

    const val TEMP_WARM_C = 36.5f
    const val TEMP_HOT_C = 39.5f
    const val TEMP_CRITICAL_C = 43.0f

    const val RAM_WARM_MB = 900L
    const val RAM_HOT_MB = 600L
    const val RAM_CRITICAL_MB = 350L

    fun readSnapshot(context: Context): ThermalSnapshot {
        val appCtx = context.applicationContext
        val batteryTempC = readBatteryTempC(appCtx)
        val powerStatus = readPowerThermalStatus(appCtx)
        val (availMb, totalMb, lowMem) = readMemoryStats(appCtx)
        val level = classifyLevel(
            batteryTempC = batteryTempC,
            powerThermalStatus = powerStatus,
            isLowMemory = lowMem,
            availableRamMb = availMb
        )
        return ThermalSnapshot(
            level = level,
            batteryTempC = batteryTempC,
            powerThermalStatus = powerStatus,
            availableRamMb = availMb,
            totalRamMb = totalMb,
            isLowMemory = lowMem
        )
    }

    internal fun classifyLevel(
        batteryTempC: Float?,
        powerThermalStatus: Int,
        isLowMemory: Boolean,
        availableRamMb: Long
    ): ThermalLevel {
        val temp = batteryTempC ?: 0f
        val ramKnown = availableRamMb > 0L
        return when {
            powerThermalStatus >= 3 || temp >= TEMP_CRITICAL_C || (isLowMemory && ramKnown && availableRamMb < RAM_CRITICAL_MB) ->
                ThermalLevel.CRITICAL
            powerThermalStatus == 2 || temp >= TEMP_HOT_C || (ramKnown && availableRamMb < RAM_HOT_MB) ->
                ThermalLevel.HOT
            powerThermalStatus == 1 || temp >= TEMP_WARM_C || (ramKnown && availableRamMb < RAM_WARM_MB) ->
                ThermalLevel.WARM
            else -> ThermalLevel.COOL
        }
    }

    /**
     * Caps CPU thread usage for FFmpeg (e.g. 2 cores instead of 4+) to keep phones cool and stable.
     */
    internal fun recommendRenderThreads(
        availableCores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
        level: ThermalLevel,
        coolModeEnabled: Boolean
    ): Int {
        val halfCores = (availableCores / 2).coerceAtLeast(1)
        return when {
            level == ThermalLevel.CRITICAL || level == ThermalLevel.HOT -> 1
            coolModeEnabled -> halfCores.coerceIn(1, 2)
            else -> halfCores.coerceIn(1, 4)
        }
    }

    /**
     * Cooldown gap between consecutive clips so MediaCodec buffers, native RAM, and heat dissipate.
     */
    internal fun recommendedCooldownMs(level: ThermalLevel, coolModeEnabled: Boolean): Long = when (level) {
        ThermalLevel.CRITICAL -> 25_000L
        ThermalLevel.HOT -> 18_000L
        ThermalLevel.WARM -> if (coolModeEnabled) 6_000L else 3_000L
        ThermalLevel.COOL -> if (coolModeEnabled) 2_500L else 1_200L
    }

    /**
     * Automatically drops render resolution to 720p when warm/low-RAM to cut YUV frame memory >55%.
     */
    internal fun shouldForce720p(
        requested720p: Boolean,
        level: ThermalLevel,
        availableRamMb: Long,
        totalRamMb: Long,
        coolModeEnabled: Boolean
    ): Boolean {
        if (requested720p) return true
        if (level == ThermalLevel.HOT || level == ThermalLevel.CRITICAL) return true
        if (availableRamMb in 1L..1100L) return true
        if (coolModeEnabled && availableRamMb in 1L..1600L) return true
        if (coolModeEnabled && totalRamMb in 1L..4500L) return true
        return false
    }

    /**
     * Builds low-CPU / low-RAM FFmpeg thread flags so decoder, filtergraph, and encoder never
     * spawn unbounded threads across all cores.
     */
    internal fun buildThreadArgs(threads: Int): List<String> {
        val safeThreads = threads.coerceIn(1, 4)
        return listOf(
            "-threads", safeThreads.toString(),
            "-filter_threads", "1",
            "-filter_complex_threads", "1"
        )
    }

    internal fun buildEncoderSafetyArgs(encoder: String, threads: Int): List<String> {
        val safeThreads = threads.coerceIn(1, 4)
        return when (encoder) {
            "libx264" -> listOf(
                "-preset", "ultrafast",
                "-crf", "23",
                "-pix_fmt", "yuv420p",
                "-threads", safeThreads.toString(),
                "-x264-params", "rc-lookahead=8:sync-lookahead=0:ref=1:bframes=0:threads=$safeThreads",
                "-max_muxing_queue_size", "512"
            )
            "mpeg4" -> listOf(
                "-q:v", "5",
                "-pix_fmt", "yuv420p",
                "-max_muxing_queue_size", "512"
            )
            else -> listOf(
                "-max_muxing_queue_size", "512"
            )
        }
    }

    /**
     * Checks thermal & memory health before starting a clip in a batch.
     * Waits briefly for the phone to cool down when HOT; returns `false` if the phone stays
     * CRITICAL / overheated so the caller can pause the batch safely instead of crashing.
     */
    suspend fun waitForSafeRenderWindow(
        context: Context,
        enabled: Boolean,
        coolModeEnabled: Boolean,
        isStopped: () -> Boolean,
        onSnapshot: (ThermalSnapshot) -> Unit,
        onWaitingMessage: (String) -> Unit
    ): Pair<Boolean, ThermalSnapshot> {
        var snap = readSnapshot(context)
        onSnapshot(snap)
        if (!enabled) return true to snap

        val maxCooldownSteps = 5
        var step = 0
        while (step < maxCooldownSteps && (snap.level == ThermalLevel.HOT || snap.level == ThermalLevel.CRITICAL)) {
            if (isStopped()) return false to snap
            val waitMs = if (snap.level == ThermalLevel.CRITICAL) 15_000L else 12_000L
            onWaitingMessage(
                "Thermal Guard: ${snap.summary} — pausing ${waitMs / 1000}s to cool down (${step + 1}/$maxCooldownSteps)..."
            )
            System.gc()
            delay(waitMs)
            snap = readSnapshot(context)
            onSnapshot(snap)
            step++
        }

        val safeToContinue = snap.level != ThermalLevel.CRITICAL
        return safeToContinue to snap
    }

    private fun readBatteryTempC(context: Context): Float? = try {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val rawTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        if (rawTenths in -100..1000) rawTenths / 10f else null
    } catch (_: Throwable) {
        null
    }

    private fun readPowerThermalStatus(context: Context): Int = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
        } else {
            0
        }
    } catch (_: Throwable) {
        0
    }

    private fun readMemoryStats(context: Context): Triple<Long, Long, Boolean> = try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        if (am != null) {
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            Triple(
                info.availMem / (1024L * 1024L),
                info.totalMem / (1024L * 1024L),
                info.lowMemory
            )
        } else {
            Triple(0L, 0L, false)
        }
    } catch (_: Throwable) {
        Triple(0L, 0L, false)
    }
}
