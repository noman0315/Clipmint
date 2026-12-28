package com.example.data.local

import android.content.Context
import com.example.data.model.ClipEditOptions

/**
 * Remembers the user's Create-screen Edit card preferences locally without
 * touching SettingsRepository.kt or the Room schema.
 */
data class CreateEditDefaults(
    val captionPreset: String = "bold",
    val captionFont: String = "",
    val spokenWordColor: String = "",
    val otherWordsColor: String = "",
    val captionPlacementLabel: String = "Bottom",
    val captionSize: String = "m",
    val layoutMode: String = "auto",
    val reframeProfile: String = "irl",
    // Step 3 edit controls with exact requested defaults
    val cutPausesAndFillers: Boolean = true,
    val punchIns: Boolean = true,
    val showHookLine: Boolean = true,
    val keepClipTitleOnTop: Boolean = false,
    val showEmojis: Boolean = false,
    val autoBRoll: Boolean = false,
    val showLogo: Boolean = false,
    val logoPath: String? = null,
    val logoCorner: String = "top_right",
    val musicEnabled: Boolean = false,
    val musicLevel: String = "medium", // "low", "medium", "high" (used when musicEnabled == true)
    val addSfx: Boolean = false,
    val reactionOnBigMoment: Boolean = false,
    val reactionEmoji: String = "🔥",
    val replayOpener: Boolean = true,
    val voiceBoostLevel: String = "off" // "off", "little", "lot"
) {
    fun toClipEditOptions(
        aspectRatio: String,
        isStreamContent: Boolean,
        hasStockKeys: Boolean,
        resolvedLogoPath: String?
    ): ClipEditOptions {
        val placement = when (captionPlacementLabel) {
            "Top" -> ClipEditOptions.PLACEMENT_TOP
            "Middle" -> ClipEditOptions.PLACEMENT_MIDDLE
            "Auto" -> ClipEditOptions.PLACEMENT_AUTO
            else -> ClipEditOptions.PLACEMENT_BOTTOM
        }
        val effectiveMusicLevel = if (musicEnabled) musicLevel.lowercase().ifBlank { "medium" } else "off"
        val effectiveLogoPath = if (showLogo && !resolvedLogoPath.isNullOrBlank()) resolvedLogoPath else null
        val effectiveBRoll = autoBRoll && !isStreamContent && hasStockKeys

        return ClipEditOptions(
            captionPreset = captionPreset,
            captionFont = captionFont,
            spokenWordColor = spokenWordColor,
            otherWordsColor = otherWordsColor,
            captionPlacement = placement,
            captionSize = captionSize,
            aspectRatio = aspectRatio,
            layoutMode = layoutMode,
            reframeProfile = reframeProfile,
            cutPauses = cutPausesAndFillers,
            cutFillers = cutPausesAndFillers,
            punchIns = punchIns,
            showHookLine = showHookLine,
            showPersistentTitle = keepClipTitleOnTop,
            showEmojis = showEmojis,
            autoBRoll = effectiveBRoll,
            isStreamContent = isStreamContent,
            logoPath = effectiveLogoPath,
            logoCorner = logoCorner,
            musicPath = null,
            musicLevel = effectiveMusicLevel,
            musicVolume = when (effectiveMusicLevel) {
                "low" -> 0.10f
                "high" -> 0.35f
                "medium" -> 0.20f
                else -> 0f
            },
            addSfx = addSfx,
            useCustomSfxAuto = addSfx,
            reactionOnBigMoment = reactionOnBigMoment,
            reactionEmoji = if (reactionOnBigMoment) reactionEmoji.ifBlank { "🔥" } else "",
            replayOpener = replayOpener,
            voiceBoostLevel = voiceBoostLevel.lowercase().ifBlank { "off" }
        )
    }
}

object EditDefaultsStore {
    private const val PREFS_NAME = "clipmint_edit_defaults"

    fun load(context: Context): CreateEditDefaults {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return CreateEditDefaults(
            captionPreset = p.getString("captionPreset", "bold") ?: "bold",
            captionFont = p.getString("captionFont", "") ?: "",
            spokenWordColor = p.getString("spokenWordColor", "") ?: "",
            otherWordsColor = p.getString("otherWordsColor", "") ?: "",
            captionPlacementLabel = p.getString("captionPlacementLabel", "Bottom") ?: "Bottom",
            captionSize = p.getString("captionSize", "m") ?: "m",
            layoutMode = p.getString("layoutMode", "auto") ?: "auto",
            reframeProfile = p.getString("reframeProfile", "irl") ?: "irl",
            cutPausesAndFillers = p.getBoolean("cutPausesAndFillers", true),
            punchIns = p.getBoolean("punchIns", true),
            showHookLine = p.getBoolean("showHookLine", true),
            keepClipTitleOnTop = p.getBoolean("keepClipTitleOnTop", false),
            showEmojis = p.getBoolean("showEmojis", false),
            autoBRoll = p.getBoolean("autoBRoll", false),
            showLogo = p.getBoolean("showLogo", false),
            logoPath = p.getString("logoPath", null)?.takeIf { it.isNotBlank() },
            logoCorner = p.getString("logoCorner", "top_right") ?: "top_right",
            musicEnabled = p.getBoolean("musicEnabled", false),
            musicLevel = p.getString("musicLevel", "medium") ?: "medium",
            addSfx = p.getBoolean("addSfx", false),
            reactionOnBigMoment = p.getBoolean("reactionOnBigMoment", false),
            reactionEmoji = p.getString("reactionEmoji", "🔥") ?: "🔥",
            replayOpener = p.getBoolean("replayOpener", true),
            voiceBoostLevel = p.getString("voiceBoostLevel", "off") ?: "off"
        )
    }

    fun save(context: Context, defaults: CreateEditDefaults) {
        val p = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        p.edit()
            .putString("captionPreset", defaults.captionPreset)
            .putString("captionFont", defaults.captionFont)
            .putString("spokenWordColor", defaults.spokenWordColor)
            .putString("otherWordsColor", defaults.otherWordsColor)
            .putString("captionPlacementLabel", defaults.captionPlacementLabel)
            .putString("captionSize", defaults.captionSize)
            .putString("layoutMode", defaults.layoutMode)
            .putString("reframeProfile", defaults.reframeProfile)
            .putBoolean("cutPausesAndFillers", defaults.cutPausesAndFillers)
            .putBoolean("punchIns", defaults.punchIns)
            .putBoolean("showHookLine", defaults.showHookLine)
            .putBoolean("keepClipTitleOnTop", defaults.keepClipTitleOnTop)
            .putBoolean("showEmojis", defaults.showEmojis)
            .putBoolean("autoBRoll", defaults.autoBRoll)
            .putBoolean("showLogo", defaults.showLogo)
            .putString("logoPath", defaults.logoPath.orEmpty())
            .putString("logoCorner", defaults.logoCorner)
            .putBoolean("musicEnabled", defaults.musicEnabled)
            .putString("musicLevel", defaults.musicLevel)
            .putBoolean("addSfx", defaults.addSfx)
            .putBoolean("reactionOnBigMoment", defaults.reactionOnBigMoment)
            .putString("reactionEmoji", defaults.reactionEmoji)
            .putBoolean("replayOpener", defaults.replayOpener)
            .putString("voiceBoostLevel", defaults.voiceBoostLevel)
            .apply()
    }
}
