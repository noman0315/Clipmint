package com.example

import com.example.core.media.MediaEngineManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MediaEngineManagerUnitTest {

    @Test
    fun selectBestAbi_prefersNativeLibDirMatchThenSupportedAbis() {
        val available = setOf("arm64-v8a", "x86_64")
        assertEquals(
            "arm64-v8a",
            MediaEngineManager.selectBestAbi(
                nativeLibDirName = "arm64",
                supportedAbis = listOf("x86_64", "arm64-v8a"),
                availableAbis = available
            )
        )
        assertEquals(
            "x86_64",
            MediaEngineManager.selectBestAbi(
                nativeLibDirName = "x86_64",
                supportedAbis = listOf("arm64-v8a", "x86_64"),
                availableAbis = available
            )
        )
        assertEquals(
            "arm64-v8a",
            MediaEngineManager.selectBestAbi(
                nativeLibDirName = "unknown",
                supportedAbis = listOf("arm64-v8a", "armeabi-v7a"),
                availableAbis = available
            )
        )
    }

    @Test
    fun bundledFfmpegRuntimeLibs_existForBothAbis() {
        val baseCandidates = listOf(
            File("src/main/assets/ffmpeg_deps"),
            File("app/src/main/assets/ffmpeg_deps")
        )
        val baseDir = baseCandidates.firstOrNull { it.exists() }
        assertTrue("Expected assets/ffmpeg_deps directory to exist", baseDir != null)
        for (abi in listOf("arm64-v8a", "x86_64")) {
            val abiDir = File(baseDir!!, abi)
            assertTrue("Missing ABI dir: ${abiDir.path}", abiDir.isDirectory)
            for (lib in MediaEngineManager.FFMPEG_RUNTIME_LIBS) {
                val f = File(abiDir, lib)
                assertTrue("Missing runtime lib: ${f.path}", f.exists() && f.length() > 1000L)
            }
        }
    }
}
