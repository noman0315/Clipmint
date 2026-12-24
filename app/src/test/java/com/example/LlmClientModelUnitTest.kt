package com.example

import com.example.core.network.LlmClient
import com.example.data.model.AiProvider
import com.example.data.model.AppSettings
import com.example.data.model.TranscriptionEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LlmClientModelUnitTest {

    @Test
    fun providers_onlyGeminiAndGroqRemain() {
        assertEquals(listOf(AiProvider.GEMINI, AiProvider.GROQ), AiProvider.entries)
        assertEquals(AiProvider.GEMINI, AiProvider.fromId("openrouter"))
        assertEquals(AiProvider.GEMINI, AiProvider.fromId("anthropic"))
        assertEquals(AiProvider.GEMINI, AiProvider.fromId("openai"))
        assertEquals(AiProvider.GEMINI, AiProvider.fromId("ollama"))
        assertEquals(AiProvider.GROQ, AiProvider.fromId("groq"))
    }

    @Test
    fun detectFromKeyPrefix_onlyMatchesGeminiAndGroq() {
        assertEquals(AiProvider.GEMINI, AiProvider.detectFromKeyPrefix("AIzaSyABC123456"))
        assertEquals(AiProvider.GROQ, AiProvider.detectFromKeyPrefix("gsk_ABC123456"))
        assertNull(AiProvider.detectFromKeyPrefix("sk-or-v1-123"))
        assertNull(AiProvider.detectFromKeyPrefix("sk-ant-123"))
        assertNull(AiProvider.detectFromKeyPrefix("sk-proj-123"))
    }

    @Test
    fun deprecatedGeminiModels_autoUpgradeTo35FlashLite() {
        assertEquals("gemini-3.5-flash-lite", AiProvider.normalizeModelId(AiProvider.GEMINI, "gemini-2.5-flash"))
        assertEquals("gemini-3.5-flash-lite", AiProvider.normalizeModelId(AiProvider.GEMINI, "models/gemini-2.5-flash-lite"))
        assertEquals("gemini-3.5-flash-lite", AiProvider.normalizeModelId(AiProvider.GEMINI, "gemini-2.0-flash"))
        assertEquals("gemini-3.8-flash", AiProvider.normalizeModelId(AiProvider.GEMINI, "gemini-3.8-flash"))

        val candidates = LlmClient.candidateModels(AiProvider.GEMINI, "gemini-2.5-flash")
        assertEquals("gemini-3.5-flash-lite", candidates.first())
        assertTrue(candidates.contains("gemini-3.8-flash"))
        assertFalse(candidates.contains("gemini-2.5-flash"))
        assertFalse(candidates.contains("gemini-2.0-flash"))
    }

    @Test
    fun sortGeminiModels_prefersCurrent3xAndDropsDeprecated() {
        val sorted = LlmClient.sortGeminiModels(
            listOf(
                "gemini-2.5-flash",
                "gemini-2.0-flash",
                "gemini-flash-latest",
                "gemini-3.8-flash",
                "gemini-3.5-flash-lite"
            )
        )
        assertEquals("gemini-3.5-flash-lite", sorted[0])
        assertEquals("gemini-3.8-flash", sorted[1])
        assertFalse(sorted.contains("gemini-2.5-flash"))
        assertFalse(sorted.contains("gemini-2.0-flash"))
    }

    @Test
    fun transcriptionEngine_andSettingsModelFor_useCleanDefaults() {
        val settings = AppSettings(modelIds = mapOf(AiProvider.GEMINI to "gemini-2.0-flash"))
        assertEquals("gemini-3.5-flash-lite", settings.modelFor(AiProvider.GEMINI))
        assertEquals("llama-3.3-70b-versatile", settings.modelFor(AiProvider.GROQ))
        assertEquals("Gemini audio", TranscriptionEngine.GEMINI_AUDIO.label)
        assertEquals("Groq audio", TranscriptionEngine.GROQ_WHISPER.label)
    }
}
