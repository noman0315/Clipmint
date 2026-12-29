package com.example.core.render

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.File
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.sqrt

data class LoudestMoment(
    val offsetSeconds: Double,
    val alreadyOpensOnIt: Boolean
)

/**
 * Scans the clip's audio track natively using MediaExtractor + MediaCodec
 * to find its loudest 2-second window with zero temp files.
 */
object LoudestMomentDetector {
    private const val BUCKET_SECONDS = 0.5
    private const val WINDOW_SECONDS = 2.0
    private const val OPENING_THRESHOLD_SECONDS = 2.5

    /**
     * Finds moments where the audio suddenly jumps (laughter, shouting, punchlines)
     * relative to the clip's median loudness so Single Speaker zooms only trigger on real energy.
     */
    fun findAudioSpikeWindows(
        sourceFile: File,
        startSeconds: Double,
        durationSeconds: Double,
        maxWindows: Int = 3
    ): List<TimeWindow> {
        if (!sourceFile.exists() || durationSeconds <= 5.0) return emptyList()
        val rms = computeRmsBuckets(sourceFile, startSeconds, durationSeconds) ?: return emptyList()
        val nonZero = rms.filter { it > 0.002 }.sorted()
        if (nonZero.size < 4) return emptyList()
        val median = nonZero[nonZero.size / 2]
        val spikeThreshold = maxOf(0.06, median * 1.9)

        val candidates = mutableListOf<Pair<Double, Double>>() // (timeSec, rms)
        for (i in rms.indices) {
            val t = i * BUCKET_SECONDS
            if (t < 1.5 || t > durationSeconds - 2.0) continue
            val valRms = rms[i]
            val prevRms = if (i > 0) rms[i - 1] else median
            if (valRms >= spikeThreshold && valRms >= prevRms * 1.25) {
                candidates.add(t to valRms)
            }
        }
        if (candidates.isEmpty()) return emptyList()

        // Pick strongest spikes spaced at least 5.0s apart so zoom feels natural, never jumpy
        val picked = mutableListOf<TimeWindow>()
        for ((t, _) in candidates.sortedByDescending { it.second }) {
            if (picked.any { kotlin.math.abs(it.startSec - t) < 5.0 }) continue
            val winStart = (t - 0.15).coerceAtLeast(1.0)
            val winEnd = (winStart + 2.0).coerceAtMost(durationSeconds)
            if (winEnd - winStart >= 1.2) {
                picked.add(TimeWindow(winStart, winEnd))
            }
            if (picked.size >= maxWindows) break
        }
        return picked.sortedBy { it.startSec }
    }

    fun findLoudestMoment(
        sourceFile: File,
        startSeconds: Double,
        durationSeconds: Double
    ): LoudestMoment? {
        if (!sourceFile.exists() || durationSeconds <= 3.0) return null
        val rms = computeRmsBuckets(sourceFile, startSeconds, durationSeconds) ?: return null
        val bucketCount = rms.size

        val winBuckets = (WINDOW_SECONDS / BUCKET_SECONDS).toInt().coerceAtLeast(1)
        val maxStartBucket = (bucketCount - winBuckets).coerceAtLeast(0)
        var bestBucket = 0
        var bestEnergy = -1.0
        for (b in 0..maxStartBucket) {
            var sum = 0.0
            for (k in 0 until minOf(winBuckets, bucketCount - b)) {
                sum += rms[b + k]
            }
            if (sum > bestEnergy) {
                bestEnergy = sum
                bestBucket = b
            }
        }
        val offsetSec = (bestBucket * BUCKET_SECONDS)
            .coerceIn(0.0, (durationSeconds - WINDOW_SECONDS).coerceAtLeast(0.0))
        return LoudestMoment(
            offsetSeconds = offsetSec,
            alreadyOpensOnIt = offsetSec <= OPENING_THRESHOLD_SECONDS
        )
    }

    private fun computeRmsBuckets(
        sourceFile: File,
        startSeconds: Double,
        durationSeconds: Double
    ): DoubleArray? {
        val bucketCount = ceil(durationSeconds / BUCKET_SECONDS).toInt().coerceAtLeast(1)
        val sumSq = DoubleArray(bucketCount)
        val sampleCount = LongArray(bucketCount)

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(sourceFile.absolutePath)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = i
                    format = f
                    break
                }
            }
            if (audioTrack < 0 || format == null) return null
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            extractor.selectTrack(audioTrack)
            val startUs = (startSeconds.coerceAtLeast(0.0) * 1_000_000.0).toLong()
            val endUs = ((startSeconds + durationSeconds) * 1_000_000.0).toLong()
            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var loops = 0
            val maxLoops = 4000
            val scanDeadlineMs = System.currentTimeMillis() + 8_000L

            while (!outputDone && loops++ < maxLoops && System.currentTimeMillis() < scanDeadlineMs) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)
                        if (buf != null) {
                            val sampleSize = extractor.readSampleData(buf, 0)
                            val sampleTimeUs = extractor.sampleTime
                            if (sampleSize < 0 || sampleTimeUs > endUs) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, sampleTimeUs, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                if (outIdx >= 0) {
                    val outBuf = codec.getOutputBuffer(outIdx)
                    if (outBuf != null && info.size > 0 && info.presentationTimeUs in startUs..endUs) {
                        val relSec = (info.presentationTimeUs - startUs) / 1_000_000.0
                        val bucket = (relSec / BUCKET_SECONDS).toInt().coerceIn(0, bucketCount - 1)
                        outBuf.position(info.offset)
                        outBuf.limit(info.offset + info.size)
                        val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                        var acc = 0.0
                        var n = 0L
                        // Sample every 4th value for fast energy scan
                        var i = 0
                        val rem = shortBuf.remaining()
                        while (i < rem) {
                            val s = shortBuf.get(i).toDouble() / 32768.0
                            acc += s * s
                            n++
                            i += 4
                        }
                        if (n > 0) {
                            sumSq[bucket] += acc
                            sampleCount[bucket] += n
                        }
                    }
                    codec.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputDone = true
                    }
                } else if (outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone) {
                    // Drain finished
                    break
                }
            }

            val rms = DoubleArray(bucketCount) { i ->
                if (sampleCount[i] > 0) sqrt(sumSq[i] / sampleCount[i]) else 0.0
            }
            if (rms.all { it <= 0.0001 }) null else rms
        } catch (_: Throwable) {
            null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }
}
