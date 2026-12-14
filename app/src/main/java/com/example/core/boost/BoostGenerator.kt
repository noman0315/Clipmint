package com.example.core.boost

import com.example.core.network.LlmClient
import com.example.core.ranking.ClipMintPrompts
import com.example.core.ranking.PromptParser
import com.example.data.model.AppSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class PlatformBoostPack(
    val title: String = "",
    val altTitles: List<String> = emptyList(),
    val description: String = "",
    val hashtags: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val pinnedComment: String = "",
    val bestTimeHint: String = "Evening 6–9 PM local"
) {
    fun hashtagsLine(): String = hashtags.joinToString(" ")
    fun fullCopyText(): String = buildString {
        if (title.isNotBlank()) appendLine(title)
        if (description.isNotBlank()) {
            appendLine()
            appendLine(description)
        }
        if (hashtags.isNotEmpty()) {
            appendLine()
            append(hashtagsLine())
        }
    }.trim()

    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title)
        put("alt_titles", JSONArray(altTitles))
        put("description", description)
        put("hashtags", JSONArray(hashtags))
        put("tags", JSONArray(tags))
        put("pinned_comment", pinnedComment)
        put("best_time_hint", bestTimeHint)
    }

    companion object {
        fun fromJson(obj: JSONObject?): PlatformBoostPack {
            if (obj == null) return PlatformBoostPack()
            return PlatformBoostPack(
                title = obj.optString("title", ""),
                altTitles = obj.optJSONArray("alt_titles").toStringList(),
                description = obj.optString("description", ""),
                hashtags = obj.optJSONArray("hashtags").toStringList(),
                tags = obj.optJSONArray("tags").toStringList(),
                pinnedComment = obj.optString("pinned_comment", ""),
                bestTimeHint = obj.optString("best_time_hint", "Evening 6–9 PM local")
            )
        }

        private fun JSONArray?.toStringList(): List<String> {
            if (this == null) return emptyList()
            return (0 until length()).mapNotNull { optString(it).takeIf { s -> s.isNotBlank() } }
        }
    }
}

data class ClipBoostData(
    val clipId: Long = 0L,
    val subject: String = "",
    val youtubeShorts: PlatformBoostPack = PlatformBoostPack(),
    val instagramReels: PlatformBoostPack = PlatformBoostPack(),
    val tiktok: PlatformBoostPack = PlatformBoostPack(),
    val postedPlatforms: Set<String> = emptySet(),
    val views: Int = 0,
    val likes: Int = 0,
    val comments: Int = 0,
    val updatedAtMillis: Long = 0L
) {
    val hasContent: Boolean
        get() = youtubeShorts.title.isNotBlank() || instagramReels.title.isNotBlank() || tiktok.title.isNotBlank()

    val engagementRatePercent: Double
        get() = if (views <= 0) 0.0 else ((likes + comments).toDouble() / views.toDouble()) * 100.0

    fun toJson(): String = JSONObject().apply {
        put("clipId", clipId)
        put("subject", subject)
        put("youtube", youtubeShorts.toJson())
        put("reels", instagramReels.toJson())
        put("tiktok", tiktok.toJson())
        put("postedPlatforms", JSONArray(postedPlatforms.toList()))
        put("views", views)
        put("likes", likes)
        put("comments", comments)
        put("updatedAtMillis", updatedAtMillis)
    }.toString(2)

    companion object {
        fun fromJson(raw: String): ClipBoostData {
            val obj = JSONObject(raw)
            val postedArr = obj.optJSONArray("postedPlatforms")
            val posted = buildSet {
                if (postedArr != null) {
                    for (i in 0 until postedArr.length()) {
                        val s = postedArr.optString(i)
                        if (s.isNotBlank()) add(s)
                    }
                }
            }
            return ClipBoostData(
                clipId = obj.optLong("clipId", 0L),
                subject = obj.optString("subject", ""),
                youtubeShorts = PlatformBoostPack.fromJson(obj.optJSONObject("youtube")),
                instagramReels = PlatformBoostPack.fromJson(obj.optJSONObject("reels")),
                tiktok = PlatformBoostPack.fromJson(obj.optJSONObject("tiktok")),
                postedPlatforms = posted,
                views = obj.optInt("views", 0),
                likes = obj.optInt("likes", 0),
                comments = obj.optInt("comments", 0),
                updatedAtMillis = obj.optLong("updatedAtMillis", 0L)
            )
        }

        fun loadForClip(outputDir: File, clipId: Long): ClipBoostData {
            val f = File(outputDir, "clip_${clipId}_boost.json")
            return if (f.exists()) {
                try {
                    fromJson(f.readText())
                } catch (_: Exception) {
                    ClipBoostData(clipId = clipId)
                }
            } else ClipBoostData(clipId = clipId)
        }

        fun saveForClip(outputDir: File, data: ClipBoostData) {
            outputDir.mkdirs()
            val f = File(outputDir, "clip_${data.clipId}_boost.json")
            f.writeText(data.toJson())
        }
    }
}

object BoostGenerator {

    suspend fun generateBoost(
        settings: AppSettings,
        clipId: Long,
        clipTitle: String,
        viralityReason: String,
        transcriptSnippet: String,
        existing: ClipBoostData
    ): Result<ClipBoostData> {
        val hasAnyKey = settings.hasKeyFor(settings.primaryProvider) ||
            settings.apiKeys.values.any { it.isNotBlank() }
        if (!hasAnyKey) {
            return Result.failure(
                IllegalStateException("Add an AI API key in Settings first to generate Boost titles & captions.")
            )
        }
        val prompt = ClipMintPrompts.buildBoostPrompt(
            clipTitle = clipTitle,
            transcriptSnippet = transcriptSnippet,
            viralityReason = viralityReason
        )
        val llmRes = LlmClient.generateText(
            settings = settings,
            systemPrompt = "Return strictly valid JSON with YouTube Shorts, Instagram Reels, and TikTok packaging.",
            userPrompt = prompt,
            temperature = 0.45
        )
        val resp = llmRes.getOrElse { return Result.failure(it) }
        return try {
            val clean = PromptParser.stripCodeFences(resp.text)
            val obj = JSONObject(clean)
            val generated = existing.copy(
                clipId = clipId,
                subject = obj.optString("subject", clipTitle),
                youtubeShorts = PlatformBoostPack.fromJson(obj.optJSONObject("youtube")),
                instagramReels = PlatformBoostPack.fromJson(obj.optJSONObject("reels")),
                tiktok = PlatformBoostPack.fromJson(obj.optJSONObject("tiktok")),
                updatedAtMillis = System.currentTimeMillis()
            )
            Result.success(generated)
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Could not parse Boost JSON: ${e.message}"))
        }
    }
}
