package com.example.core.render

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Generates clean, royalty-free 16-bit PCM WAV sound effects in pure Kotlin
 * so no copyrighted audio assets need to be bundled inside the APK.
 */
object SfxGenerator {

    private const val SAMPLE_RATE = 44100

    fun getOrCreateSfx(context: Context, kind: String): File {
        val dir = File(context.cacheDir, "sfx").apply { mkdirs() }
        val file = File(dir, "sfx_$kind.wav")
        if (file.exists() && file.length() > 1024L) return file

        val samples = when (kind) {
            "pop" -> synthPop()
            "ding" -> synthDing()
            else -> synthWhoosh()
        }
        writeWav(file, samples)
        return file
    }

    private fun synthPop(): ShortArray {
        val count = (SAMPLE_RATE * 0.14).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 320.0 + 900.0 * exp(-t * 28.0)
            val env = exp(-t * 24.0) * 0.72
            (sin(2.0 * PI * freq * t) * env * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun synthDing(): ShortArray {
        val count = (SAMPLE_RATE * 0.36).toInt()
        return ShortArray(count) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val env = exp(-t * 9.5) * 0.55
            val wave = 0.65 * sin(2.0 * PI * 1046.5 * t) + 0.35 * sin(2.0 * PI * 2093.0 * t)
            (wave * env * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun synthWhoosh(): ShortArray {
        val count = (SAMPLE_RATE * 0.28).toInt()
        val rng = Random(42)
        var filtered = 0.0
        return ShortArray(count) { i ->
            val progress = i.toDouble() / count
            val env = sin(progress * PI) * 0.55
            val alpha = 0.06 + 0.35 * sin(progress * PI)
            val white = rng.nextDouble(-1.0, 1.0)
            filtered += alpha * (white - filtered)
            (filtered * env * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
        }
    }

    private fun writeWav(file: File, pcm: ShortArray) {
        val dataBytes = pcm.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(36 + dataBytes)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1) // PCM
        header.putShort(1) // mono
        header.putInt(SAMPLE_RATE)
        header.putInt(SAMPLE_RATE * 2)
        header.putShort(2)
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataBytes)

        val body = ByteBuffer.allocate(dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        for (sample in pcm) body.putShort(sample)

        FileOutputStream(file).use { fos ->
            fos.write(header.array())
            fos.write(body.array())
        }
    }
}
