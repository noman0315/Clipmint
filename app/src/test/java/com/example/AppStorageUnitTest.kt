package com.example

import com.example.core.media.AppStorage
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AppStorageUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun disposableRunEntries_markedForCleanup() {
        val runDir = tempFolder.newFolder("run_1")
        val chunksDir = runDir.resolve("chunks").apply { mkdirs() }
        val rankingDir = runDir.resolve("ranking").apply { mkdirs() }
        val tmpDir = runDir.resolve("tmp").apply { mkdirs() }
        val sourceMp4 = runDir.resolve("source.mp4").apply { writeText("video") }
        val randomMkv = runDir.resolve("clip_raw.mkv").apply { writeText("video") }
        val audioFlac = runDir.resolve("audio.flac").apply { writeText("audio") }
        val chunkAudio = runDir.resolve("chunk_001.flac").apply { writeText("audio") }
        val srt = runDir.resolve("captions.srt").apply { writeText("1\n00:00:00,000 --> 00:00:01,000\nhi") }
        val vtt = runDir.resolve("subtitles.vtt").apply { writeText("WEBVTT") }
        val ass = runDir.resolve("render.ass").apply { writeText("[Script Info]") }
        val part = runDir.resolve("download.part").apply { writeText("part") }

        assertTrue(AppStorage.isDisposableRunEntry(chunksDir))
        assertTrue(AppStorage.isDisposableRunEntry(rankingDir))
        assertTrue(AppStorage.isDisposableRunEntry(tmpDir))
        assertTrue(AppStorage.isDisposableRunEntry(sourceMp4))
        assertTrue(AppStorage.isDisposableRunEntry(randomMkv))
        assertTrue(AppStorage.isDisposableRunEntry(audioFlac))
        assertTrue(AppStorage.isDisposableRunEntry(chunkAudio))
        assertTrue(AppStorage.isDisposableRunEntry(srt))
        assertTrue(AppStorage.isDisposableRunEntry(vtt))
        assertTrue(AppStorage.isDisposableRunEntry(ass))
        assertTrue(AppStorage.isDisposableRunEntry(part))
    }

    @Test
    fun protectedRunEntries_neverMarkedForCleanup() {
        val runDir = tempFolder.newFolder("run_2")
        val clipsDir = runDir.resolve("clips").apply { mkdirs() }
        val brollDir = runDir.resolve("broll").apply { mkdirs() }
        val transcript = runDir.resolve("transcript.json").apply { writeText("{}") }
        val highlights = runDir.resolve("highlights.json").apply { writeText("[]") }
        val meta = runDir.resolve("meta.json").apply { writeText("{}") }
        val scenes = runDir.resolve("scenes.json").apply { writeText("[]") }

        assertFalse(AppStorage.isDisposableRunEntry(clipsDir))
        assertFalse(AppStorage.isDisposableRunEntry(brollDir))
        assertFalse(AppStorage.isDisposableRunEntry(transcript))
        assertFalse(AppStorage.isDisposableRunEntry(highlights))
        assertFalse(AppStorage.isDisposableRunEntry(meta))
        assertFalse(AppStorage.isDisposableRunEntry(scenes))
    }

    @Test
    fun cacheCleanup_protectsGeneratedSfxDirectory() {
        val cacheDir = tempFolder.newFolder("cache")
        val sfxDir = cacheDir.resolve("sfx").apply { mkdirs() }
        val sfxUpper = cacheDir.resolve("SFX").apply { mkdirs() }
        val imageCache = cacheDir.resolve("image_cache").apply { mkdirs() }
        val tempFile = cacheDir.resolve("scratch.tmp").apply { writeText("tmp") }

        assertFalse(AppStorage.shouldClearCacheEntry(sfxDir))
        assertFalse(AppStorage.shouldClearCacheEntry(sfxUpper))
        assertTrue(AppStorage.shouldClearCacheEntry(imageCache))
        assertTrue(AppStorage.shouldClearCacheEntry(tempFile))
    }
}
