package com.example

import com.example.core.boost.ClipBoostData
import com.example.core.boost.PlatformBoostPack
import com.example.core.render.BatchZipExporter
import com.example.core.render.ZipClipPack
import com.example.data.local.ClipEntity
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class BatchZipExporterUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun writeZipArchive_packsStoredMp4_matchingTxt_andCombinedTxtWithTitleDescriptionHashtags() {
        val fakeMp4Bytes = byteArrayOf(0x00, 0x00, 0x00, 0x18, 0x66, 0x74, 0x79, 0x70, 0x6D, 0x70, 0x34, 0x32)
        val mp4File1 = tempFolder.newFile("clip1.mp4").apply { writeBytes(fakeMp4Bytes) }
        val mp4File2 = tempFolder.newFile("clip2.mp4").apply { writeBytes(fakeMp4Bytes) }
        val outZip = tempFolder.newFile("out.zip")

        val clip1 = ClipEntity(
            id = 1L,
            runId = 10L,
            rank = 1,
            title = "Insane Final Clutch",
            filePath = mp4File1.absolutePath,
            startSeconds = 12.0,
            endSeconds = 42.0,
            finalScore = 94,
            hookScore = 92,
            momentScore = 95,
            lookScore = 90,
            energyScore = 96,
            paceScore = 88,
            reason = "Big comeback win in the last five seconds.",
            layout = "split"
        )
        val boost1 = ClipBoostData(
            clipId = 1L,
            youtubeShorts = PlatformBoostPack(
                title = "Wait For That Final Clutch!",
                description = "He pulled off an unbelievable comeback with zero time left.",
                hashtags = listOf("#clutch", "#gaming", "#shorts")
            )
        )
        val clip2 = ClipEntity(
            id = 2L,
            runId = 10L,
            rank = 2,
            title = "Funny Mic Fail",
            filePath = mp4File2.absolutePath,
            startSeconds = 50.0,
            endSeconds = 75.0,
            finalScore = 85,
            hookScore = 84,
            momentScore = 86,
            lookScore = 80,
            energyScore = 88,
            paceScore = 82,
            reason = "Mic dropped right before the joke.",
            layout = "single"
        )

        val packs = listOf(
            ZipClipPack(clip1, mp4File1, "01_Insane_Final_Clutch", boost1),
            ZipClipPack(clip2, mp4File2, "02_Funny_Mic_Fail", null)
        )
        BatchZipExporter.writeZipArchive(outZip, packs)

        ZipFile(outZip).use { zf ->
            val mp4Entry1 = zf.getEntry("01_Insane_Final_Clutch.mp4")
            assertNotNull(mp4Entry1)
            assertEquals(ZipEntry.STORED, mp4Entry1.method)
            assertArrayEquals(fakeMp4Bytes, zf.getInputStream(mp4Entry1).readBytes())

            val txtEntry1 = zf.getEntry("01_Insane_Final_Clutch.txt")
            assertNotNull(txtEntry1)
            val txt1 = zf.getInputStream(txtEntry1).bufferedReader().readText()
            assertTrue(txt1.contains("TITLE: Wait For That Final Clutch!"))
            assertTrue(txt1.contains("DESCRIPTION:"))
            assertTrue(txt1.contains("unbelievable comeback"))
            assertTrue(txt1.contains("HASHTAGS:"))
            assertTrue(txt1.contains("#clutch #gaming #shorts"))

            val txtEntry2 = zf.getEntry("02_Funny_Mic_Fail.txt")
            assertNotNull(txtEntry2)
            val txt2 = zf.getInputStream(txtEntry2).bufferedReader().readText()
            assertTrue(txt2.contains("TITLE: Funny Mic Fail"))
            assertTrue(txt2.contains("DESCRIPTION:"))
            assertTrue(txt2.contains("Mic dropped right before the joke."))
            assertTrue(txt2.contains("HASHTAGS:"))
            assertTrue(txt2.contains("#shorts"))

            val combinedEntry = zf.getEntry(BatchZipExporter.COMBINED_METADATA_FILE)
            assertNotNull(combinedEntry)
            val combined = zf.getInputStream(combinedEntry).bufferedReader().readText()
            assertTrue(combined.contains("Total clips: 2"))
            assertTrue(combined.contains("Wait For That Final Clutch!"))
            assertTrue(combined.contains("Funny Mic Fail"))
            assertTrue(combined.contains("DESCRIPTION:"))
            assertTrue(combined.contains("HASHTAGS:"))
        }
    }
}
