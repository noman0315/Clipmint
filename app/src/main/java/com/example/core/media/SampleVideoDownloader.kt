package com.example.core.media

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

/**
 * Downloads a small, public MP4 sample video directly onto the device using multiple
 * mirrors (GitHub raw first, then Google Cloud Storage) so users can test ClipMint
 * without downloading a video manually from another app.
 */
object SampleVideoDownloader {
    private val SAMPLE_URLS = listOf(
        "https://github.com/rafaelreis-hotmart/Audio-Sample-files/raw/master/sample.mp4",
        "https://github.com/chthomos/video-media-samples/raw/master/big_buck_bunny_30s_480p.mp4",
        "https://test-videos.co.uk/vids/bigbuckbunny/mp4/h264/360/Big_Buck_Bunny_360_10s_1MB.mp4"
    )
    private const val SAMPLE_FILENAME = "clipmint_test_sample.mp4"
    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    private val client = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(true)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    suspend fun downloadTestVideo(context: Context): Result<Uri> = withContext(Dispatchers.IO) {
        val dir = context.getExternalFilesDir("sources") ?: File(context.filesDir, "sources")
        dir.mkdirs()
        val outFile = File(dir, SAMPLE_FILENAME)
        if (outFile.exists() && outFile.length() > 50_000L) {
            return@withContext Result.success(Uri.fromFile(outFile))
        }

        var lastError = "All sample video mirrors failed."
        for (url in SAMPLE_URLS) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept", "*/*")
                    .get()
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "Mirror returned HTTP ${resp.code}."
                        return@use
                    }
                    val body = resp.body
                    if (body == null) {
                        lastError = "Empty download response."
                        return@use
                    }
                    val tempFile = File(dir, "$SAMPLE_FILENAME.part")
                    body.byteStream().use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    if (tempFile.length() > 50_000L) {
                        if (outFile.exists()) outFile.delete()
                        tempFile.renameTo(outFile)
                        return@withContext Result.success(Uri.fromFile(outFile))
                    } else {
                        tempFile.delete()
                        lastError = "Downloaded file was unexpectedly small."
                    }
                }
            } catch (e: Exception) {
                lastError = "Download error: ${e.message?.take(120) ?: "unknown"}"
            }
        }
        Result.failure(IllegalStateException("Sample video download failed ($lastError). Use 'Local video' to pick any MP4 from your device."))
    }
}
