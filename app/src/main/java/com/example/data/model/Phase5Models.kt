package com.example.data.model

import org.json.JSONObject
import java.io.File

/**
 * Non-destructive per-clip editing configuration.
 * Persisted as JSON alongside the clip inside the run folder so Room schema stays stable.
 */
data class ClipEditOptions(
    val trimStartSeconds: Double? = null,
    val trimEndSeconds: Double? = null,
    val removeAudio: Boolean = false,
    val captionPreset: String = "bold",
    val captionFont: String = "",
    val spokenWordColor: String = "",
    val otherWordsColor: String = "",
    val captionSize: String = "m",
    val captionPlacement: Double = PLACEMENT_BOTTOM,
    val aspectRatio: String = "9:16",
    val layoutMode: String = "auto",
    val reframeProfile: String = "irl", // "irl", "podcast", "stage_comedy"
    val frameCropX: Float = 0.5f,
    val webcamBoxLeft: Float = 0.68f,
    val webcamBoxTop: Float = 0.02f,
    val webcamBoxWidth: Float = 0.28f,
    val webcamBoxHeight: Float = 0.28f,
    val hookLine: String = "",
    val persistentTitle: String = "",
    val customTextOverlay: String = "",
    val showHookLine: Boolean = false,
    val showPersistentTitle: Boolean = false,
    val cutPauses: Boolean = true,
    val cutFillers: Boolean = true,
    val punchIns: Boolean = true,
    val replayOpener: Boolean = true,
    val showEmojis: Boolean = false,
    val addSfx: Boolean = false,
    val useCustomSfxAuto: Boolean = false,
    val logoPath: String? = null,
    val logoCorner: String = "top_right",
    val musicPath: String? = null,
    val musicLevel: String = "off", // "off", "low", "medium", "high"
    val musicVolume: Float = 0f,
    val duckMusic: Boolean = true,
    val voiceBoostLevel: String = "off", // "off", "little", "lot"
    val languageCode: String = "",
    val reactionOnBigMoment: Boolean = false,
    val reactionEmoji: String = "",
    val reactionImagePath: String? = null,
    val autoBRoll: Boolean = false,
    val isStreamContent: Boolean = false,
    val bRollQuery: String = "",
    val bRollPath: String? = null,
    val customZoomTimes: List<Double> = emptyList(),
    val wordOverrides: Map<Int, String> = emptyMap()
) {
    fun toJson(): String {
        val obj = JSONObject()
        if (trimStartSeconds != null) obj.put("trimStartSeconds", trimStartSeconds)
        if (trimEndSeconds != null) obj.put("trimEndSeconds", trimEndSeconds)
        obj.put("removeAudio", removeAudio)
        obj.put("captionPreset", captionPreset)
        obj.put("captionFont", captionFont)
        obj.put("spokenWordColor", spokenWordColor)
        obj.put("otherWordsColor", otherWordsColor)
        obj.put("captionSize", captionSize)
        obj.put("captionPlacement", captionPlacement)
        obj.put("aspectRatio", aspectRatio)
        obj.put("layoutMode", layoutMode)
        obj.put("reframeProfile", reframeProfile)
        obj.put("frameCropX", frameCropX.toDouble())
        obj.put("webcamBoxLeft", webcamBoxLeft.toDouble())
        obj.put("webcamBoxTop", webcamBoxTop.toDouble())
        obj.put("webcamBoxWidth", webcamBoxWidth.toDouble())
        obj.put("webcamBoxHeight", webcamBoxHeight.toDouble())
        obj.put("hookLine", hookLine)
        obj.put("persistentTitle", persistentTitle)
        obj.put("customTextOverlay", customTextOverlay)
        obj.put("showHookLine", showHookLine)
        obj.put("showPersistentTitle", showPersistentTitle)
        obj.put("cutPauses", cutPauses)
        obj.put("cutFillers", cutFillers)
        obj.put("punchIns", punchIns)
        obj.put("replayOpener", replayOpener)
        obj.put("showEmojis", showEmojis)
        obj.put("addSfx", addSfx)
        obj.put("useCustomSfxAuto", useCustomSfxAuto)
        if (!logoPath.isNullOrBlank()) obj.put("logoPath", logoPath)
        obj.put("logoCorner", logoCorner)
        if (!musicPath.isNullOrBlank()) obj.put("musicPath", musicPath)
        obj.put("musicLevel", musicLevel)
        obj.put("musicVolume", musicVolume.toDouble())
        obj.put("duckMusic", duckMusic)
        obj.put("voiceBoostLevel", voiceBoostLevel)
        obj.put("languageCode", languageCode)
        obj.put("reactionOnBigMoment", reactionOnBigMoment)
        obj.put("reactionEmoji", reactionEmoji)
        if (!reactionImagePath.isNullOrBlank()) obj.put("reactionImagePath", reactionImagePath)
        obj.put("autoBRoll", autoBRoll)
        obj.put("isStreamContent", isStreamContent)
        obj.put("bRollQuery", bRollQuery)
        if (!bRollPath.isNullOrBlank()) obj.put("bRollPath", bRollPath)
        val zoomArr = org.json.JSONArray()
        customZoomTimes.forEach { zoomArr.put(it) }
        obj.put("customZoomTimes", zoomArr)
        val overridesObj = JSONObject()
        wordOverrides.forEach { (idx, text) -> overridesObj.put(idx.toString(), text) }
        obj.put("wordOverrides", overridesObj)
        return obj.toString(2)
    }

    companion object {
        const val PLACEMENT_TOP = 0.16
        const val PLACEMENT_MIDDLE = 0.50
        const val PLACEMENT_AUTO = 0.72
        const val PLACEMENT_BOTTOM = 0.84

        fun fromJson(raw: String): ClipEditOptions {
            val obj = JSONObject(raw)
            val overrides = mutableMapOf<Int, String>()
            val overridesObj = obj.optJSONObject("wordOverrides")
            if (overridesObj != null) {
                val keys = overridesObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val idx = k.toIntOrNull()
                    if (idx != null) overrides[idx] = overridesObj.optString(k, "")
                }
            }
            fun safeOptDouble(key: String, fallback: Double): Double =
                obj.optDouble(key, fallback).takeIf { it.isFinite() } ?: fallback

            return ClipEditOptions(
                trimStartSeconds = if (obj.has("trimStartSeconds") && !obj.isNull("trimStartSeconds")) obj.optDouble("trimStartSeconds", Double.NaN).takeIf { it.isFinite() } else null,
                trimEndSeconds = if (obj.has("trimEndSeconds") && !obj.isNull("trimEndSeconds")) obj.optDouble("trimEndSeconds", Double.NaN).takeIf { it.isFinite() } else null,
                removeAudio = obj.optBoolean("removeAudio", false),
                captionPreset = obj.optString("captionPreset", "bold"),
                captionFont = obj.optString("captionFont", ""),
                spokenWordColor = obj.optString("spokenWordColor", ""),
                otherWordsColor = obj.optString("otherWordsColor", ""),
                captionSize = obj.optString("captionSize", "m"),
                captionPlacement = safeOptDouble("captionPlacement", PLACEMENT_BOTTOM).coerceIn(0.10, 0.90),
                aspectRatio = obj.optString("aspectRatio", "9:16"),
                layoutMode = obj.optString("layoutMode", "auto"),
                reframeProfile = obj.optString("reframeProfile", "irl"),
                frameCropX = safeOptDouble("frameCropX", 0.5).toFloat().coerceIn(0f, 1f),
                webcamBoxLeft = safeOptDouble("webcamBoxLeft", 0.68).toFloat().coerceIn(0f, 0.88f),
                webcamBoxTop = safeOptDouble("webcamBoxTop", 0.02).toFloat().coerceIn(0f, 0.88f),
                webcamBoxWidth = safeOptDouble("webcamBoxWidth", 0.28).toFloat().coerceIn(0.12f, 0.90f),
                webcamBoxHeight = safeOptDouble("webcamBoxHeight", 0.28).toFloat().coerceIn(0.12f, 0.90f),
                hookLine = obj.optString("hookLine", ""),
                persistentTitle = obj.optString("persistentTitle", ""),
                customTextOverlay = obj.optString("customTextOverlay", ""),
                showHookLine = obj.optBoolean("showHookLine", false),
                showPersistentTitle = obj.optBoolean("showPersistentTitle", false),
                cutPauses = obj.optBoolean("cutPauses", false),
                cutFillers = obj.optBoolean("cutFillers", false),
                punchIns = obj.optBoolean("punchIns", false),
                replayOpener = obj.optBoolean("replayOpener", false),
                showEmojis = obj.optBoolean("showEmojis", false),
                addSfx = obj.optBoolean("addSfx", false),
                useCustomSfxAuto = obj.optBoolean("useCustomSfxAuto", false),
                logoPath = obj.optString("logoPath").takeIf { it.isNotBlank() },
                logoCorner = obj.optString("logoCorner", "top_right"),
                musicPath = obj.optString("musicPath").takeIf { it.isNotBlank() },
                musicLevel = obj.optString("musicLevel", "off"),
                musicVolume = safeOptDouble("musicVolume", 0.0).toFloat().coerceIn(0f, 1f),
                duckMusic = obj.optBoolean("duckMusic", true),
                voiceBoostLevel = obj.optString("voiceBoostLevel", "off"),
                languageCode = obj.optString("languageCode", ""),
                reactionOnBigMoment = obj.optBoolean("reactionOnBigMoment", false),
                reactionEmoji = obj.optString("reactionEmoji", ""),
                reactionImagePath = obj.optString("reactionImagePath").takeIf { it.isNotBlank() },
                autoBRoll = obj.optBoolean("autoBRoll", false),
                isStreamContent = obj.optBoolean("isStreamContent", false),
                bRollQuery = obj.optString("bRollQuery", ""),
                bRollPath = obj.optString("bRollPath").takeIf { it.isNotBlank() },
                customZoomTimes = buildList {
                    val zoomArr = obj.optJSONArray("customZoomTimes")
                    if (zoomArr != null) {
                        for (i in 0 until zoomArr.length()) {
                            val v = zoomArr.optDouble(i, Double.NaN)
                            if (v.isFinite() && v >= 0.0) add(v)
                        }
                    }
                },
                wordOverrides = overrides
            )
        }

        fun loadForClip(outputDir: File, clipId: Long): ClipEditOptions {
            val file = File(outputDir, "clip_${clipId}_edit.json")
            return if (file.exists()) {
                try {
                    fromJson(file.readText())
                } catch (_: Exception) {
                    ClipEditOptions()
                }
            } else ClipEditOptions()
        }

        fun saveForClip(outputDir: File, clipId: Long, options: ClipEditOptions) {
            outputDir.mkdirs()
            val file = File(outputDir, "clip_${clipId}_edit.json")
            file.writeText(options.toJson())
        }
    }
}
