package com.example.core.render

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class BRollResult(
    val file: File,
    val source: String,
    val credit: String
)

/**
 * Fetches real stock B-roll MP4 clips from Pexels or Pixabay using the user's own API keys.
 */
object BRollFetcher {

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun fetchBRoll(
        query: String,
        destDir: File,
        pexelsKey: String,
        pixabayKey: String
    ): Result<BRollResult> = withContext(Dispatchers.IO) {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Enter a B-roll search term first."))
        }
        if (pexelsKey.isBlank() && pixabayKey.isBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Add a free Pexels or Pixabay API key in Settings first.")
            )
        }
        destDir.mkdirs()

        if (pexelsKey.isNotBlank()) {
            val res = tryPexels(cleanQuery, pexelsKey.trim(), destDir)
            if (res.isSuccess) return@withContext res
            if (pixabayKey.isBlank()) return@withContext res
        }

        if (pixabayKey.isNotBlank()) {
            return@withContext tryPixabay(cleanQuery, pixabayKey.trim(), destDir)
        }

        Result.failure(IllegalStateException("No matching B-roll clip found."))
    }

    private fun tryPexels(query: String, apiKey: String, destDir: File): Result<BRollResult> {
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://api.pexels.com/videos/search?query=$enc&orientation=portrait&per_page=3")
                .addHeader("Authorization", apiKey)
                .build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Pexels HTTP ${resp.code}"))
                }
                resp.body?.string().orEmpty()
            }
            val videos = JSONObject(body).optJSONArray("videos")
            if (videos == null || videos.length() == 0) {
                return Result.failure(IllegalStateException("No Pexels videos found for '$query'."))
            }
            val first = videos.getJSONObject(0)
            val files = first.optJSONArray("video_files")
            var bestUrl: String? = null
            var bestWidth = Int.MAX_VALUE
            if (files != null) {
                for (i in 0 until files.length()) {
                    val f = files.getJSONObject(i)
                    if (f.optString("file_type") != "video/mp4") continue
                    val w = f.optInt("width", 9999)
                    if (w in 480..1080 && w < bestWidth) {
                        bestWidth = w
                        bestUrl = f.optString("link")
                    }
                }
                if (bestUrl == null && files.length() > 0) {
                    bestUrl = files.getJSONObject(0).optString("link")
                }
            }
            if (bestUrl.isNullOrBlank()) {
                return Result.failure(IllegalStateException("No MP4 link returned by Pexels."))
            }
            val safeName = query.replace(Regex("[^a-zA-Z0-9_]"), "_").take(24)
            val outFile = File(destDir, "broll_pexels_$safeName.mp4")
            downloadFile(bestUrl, outFile)
            val user = first.optJSONObject("user")?.optString("name").orEmpty().ifBlank { "Pexels" }
            Result.success(BRollResult(outFile, "Pexels", user))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Pexels error: ${e.message}"))
        }
    }

    private fun tryPixabay(query: String, apiKey: String, destDir: File): Result<BRollResult> {
        return try {
            val enc = URLEncoder.encode(query, "UTF-8")
            val req = Request.Builder()
                .url("https://pixabay.com/api/videos/?key=$apiKey&q=$enc&per_page=3")
                .build()
            val body = client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("Pixabay HTTP ${resp.code}"))
                }
                resp.body?.string().orEmpty()
            }
            val hits = JSONObject(body).optJSONArray("hits")
            if (hits == null || hits.length() == 0) {
                return Result.failure(IllegalStateException("No Pixabay videos found for '$query'."))
            }
            val first = hits.getJSONObject(0)
            val videosObj = first.optJSONObject("videos")
            val url = videosObj?.optJSONObject("medium")?.optString("url")
                ?.takeIf { it.isNotBlank() }
                ?: videosObj?.optJSONObject("small")?.optString("url")
                ?.takeIf { it.isNotBlank() }
                ?: return Result.failure(IllegalStateException("No MP4 URL returned by Pixabay."))
            val safeName = query.replace(Regex("[^a-zA-Z0-9_]"), "_").take(24)
            val outFile = File(destDir, "broll_pixabay_$safeName.mp4")
            downloadFile(url, outFile)
            val user = first.optString("user", "Pixabay")
            Result.success(BRollResult(outFile, "Pixabay", user))
        } catch (e: Exception) {
            Result.failure(IllegalStateException("Pixabay error: ${e.message}"))
        }
    }

    private fun downloadFile(url: String, dest: File) {
        val part = File(dest.parentFile, "${dest.name}.part")
        val req = Request.Builder().url(url).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("Download HTTP ${resp.code}")
            resp.body?.byteStream()?.use { input ->
                FileOutputStream(part).use { out -> input.copyTo(out, 64 * 1024) }
            } ?: throw IllegalStateException("Empty download body")
        }
        if (dest.exists()) dest.delete()
        part.renameTo(dest)
    }
}
