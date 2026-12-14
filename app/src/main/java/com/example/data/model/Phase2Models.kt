package com.example.data.model

import com.example.core.media.TranscriptChunkResult
import com.example.core.media.TranscriptSegment
import com.example.core.media.TranscriptWord
import org.json.JSONArray
import org.json.JSONObject

enum class VideoQuality(val id: String, val label: String, val maxHeight: Int?) {
    BEST("best", "Best", null),
    P1080("1080", "1080p", 1080),
    P720("720", "720p", 720);

    companion object {
        fun fromId(id: String?): VideoQuality =
            entries.firstOrNull { it.id == id } ?: P1080
    }
}

enum class SpokenLanguage(val code: String, val label: String) {
    EN("en", "English"),
    AUTO("auto", "Auto-detect"),
    HI("hi", "Hindi"),
    ES("es", "Spanish"),
    PT("pt", "Portuguese"),
    FR("fr", "French"),
    DE("de", "German"),
    IT("it", "Italian"),
    NL("nl", "Dutch"),
    PL("pl", "Polish"),
    RU("ru", "Russian"),
    TR("tr", "Turkish"),
    AR("ar", "Arabic"),
    ID("id", "Indonesian"),
    VI("vi", "Vietnamese"),
    TH("th", "Thai"),
    JA("ja", "Japanese"),
    KO("ko", "Korean"),
    ZH("zh", "Chinese"),
    BN("bn", "Bengali"),
    TA("ta", "Tamil"),
    TE("te", "Telugu"),
    MR("mr", "Marathi"),
    UR("ur", "Urdu");

    companion object {
        fun fromCode(code: String?): SpokenLanguage =
            entries.firstOrNull { it.code == code } ?: EN
    }
}

data class ChannelVideoItem(
    val id: String,
    val title: String,
    val url: String,
    val durationSeconds: Long? = null,
    val uploadDate: String? = null
)

data class PipelineProgressUi(
    val runId: Long = 0L,
    val title: String = "",
    val stage: String = "idle", // idle, fetching, extracting_audio, transcribing, done, paused, stopped, failed
    val percent: Int = 0,
    val speedLabel: String = "",
    val elapsedSeconds: Long = 0L,
    val message: String = "",
    val errorMessage: String? = null,
    val needsNewKeyForProvider: AiProvider? = null,
    val needsYouTubeSignIn: Boolean = false,
    val logs: List<String> = emptyList(),
    val transcriptPreview: String = "",
    val transcriptWordCount: Int = 0,
    val transcriptLanguage: String = "",
    val transcriptPath: String? = null,
    val sourcePath: String? = null,
    val liveChatPath: String? = null,
    val completedChunks: Int = 0,
    val totalChunks: Int = 0,
    val isActive: Boolean = false
)

object TranscriptJsonCodec {
    fun toJson(chunk: TranscriptChunkResult): String {
        val root = JSONObject()
        root.put("language", chunk.language)
        root.put("text", chunk.text)
        val segArr = JSONArray()
        chunk.segments.forEach { s ->
            segArr.put(
                JSONObject()
                    .put("text", s.text)
                    .put("start", s.start)
                    .put("end", s.end)
            )
        }
        root.put("segments", segArr)
        val wordArr = JSONArray()
        chunk.words.forEach { w ->
            wordArr.put(
                JSONObject()
                    .put("word", w.word)
                    .put("start", w.start)
                    .put("end", w.end)
            )
        }
        root.put("words", wordArr)
        return root.toString()
    }

    fun fromJson(json: String): TranscriptChunkResult {
        val root = JSONObject(json)
        val language = root.optString("language", "en")
        val text = root.optString("text", "")
        val segments = buildList {
            val arr = root.optJSONArray("segments") ?: return@buildList
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    TranscriptSegment(
                        text = obj.optString("text", ""),
                        start = obj.optDouble("start", 0.0),
                        end = obj.optDouble("end", 0.0)
                    )
                )
            }
        }
        val words = buildList {
            val arr = root.optJSONArray("words") ?: return@buildList
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                add(
                    TranscriptWord(
                        word = obj.optString("word", ""),
                        start = obj.optDouble("start", 0.0),
                        end = obj.optDouble("end", 0.0)
                    )
                )
            }
        }
        return TranscriptChunkResult(language, text, segments, words)
    }
}
