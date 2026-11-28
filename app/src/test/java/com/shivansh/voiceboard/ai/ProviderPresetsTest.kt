// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import com.shivansh.voiceboard.security.SecretStore
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProviderPresetsTest {
    private val presets = ProviderPresets.parse(File("src/standard/assets/providers.json").readText())

    @Test fun `ships the expected providers`() {
        assertEquals(listOf("groq", "gemini", "mistral", "zai", "nvidia", "custom"), presets.map { it.id })
    }

    @Test fun `every preset is usable`() {
        presets.filter { !it.custom }.forEach { p ->
            assertTrue(ProviderUrls.isValidBaseUrl(p.baseUrl), "${p.id} base URL")
            assertTrue(p.supportsLlm, "${p.id} has an LLM")
            assertTrue(p.llm!!.defaultModel.isNotBlank(), "${p.id} LLM default")
            p.stt?.let { assertTrue(it.defaultModel.isNotBlank(), "${p.id} STT default") }
            assertNotNull(p.keyUrl, "${p.id} key URL")
            assertNotNull(p.privacyUrl, "${p.id} privacy URL")
            p.baseUrlOptions.forEach { assertTrue(ProviderUrls.isValidBaseUrl(it.url), "${p.id} option ${it.label}") }
        }
    }

    @Test fun `speech-to-text providers and modes`() {
        val stt = presets.filter { it.supportsStt }.associate { it.id to it.stt!!.mode }
        assertEquals(SttMode.OPENAI_TRANSCRIPTIONS, stt["groq"])
        assertEquals(SttMode.CHAT_INPUT_AUDIO, stt["gemini"])
        assertEquals(SttMode.OPENAI_TRANSCRIPTIONS, stt["mistral"])
        assertNull(stt["zai"])
        assertNull(stt["nvidia"])
        assertEquals("context_bias", presets.first { it.id == "mistral" }.stt!!.vocabularyField)
        assertEquals("prompt", presets.first { it.id == "groq" }.stt!!.vocabularyField)
    }

    @Test fun `providers whose model list is public are tested with a completion`() {
        // NVIDIA's GET /models answers without a key, so it can't prove a key works
        assertEquals(KeyTest.COMPLETION, presets.first { it.id == "nvidia" }.keyTest)
        assertEquals(KeyTest.COMPLETION, presets.first { it.id == "zai" }.keyTest)
        assertFalse(presets.first { it.id == "zai" }.listsModels)
    }

    @Test fun `curated cleanup models and quality presets`() {
        presets.filter { !it.custom }.forEach { p ->
            assertTrue(p.llm!!.models.isNotEmpty(), "${p.id} has curated models")
            ModelTier.entries.forEach { t -> assertNotNull(p.llm!!.modelFor(t), "${p.id} $t") }
        }
        val groq = presets.first { it.id == "groq" }.llm!!
        assertEquals("llama-3.1-8b-instant", groq.modelFor(ModelTier.FAST)!!.id)
        assertEquals("llama-3.3-70b-versatile", groq.modelFor(ModelTier.RECOMMENDED)!!.id)
        assertEquals("openai/gpt-oss-120b", groq.modelFor(ModelTier.BEST)!!.id)
        // reasoning model gets its own tweak; others get none
        assertEquals("low", (groq.extrasFor("openai/gpt-oss-120b")!!["reasoning_effort"] as kotlinx.serialization.json.JsonPrimitive).content)
        assertNull(groq.extrasFor("llama-3.3-70b-versatile"))
        // Gemini: provider extras stay, Hydrogen is the balanced pick
        val gemini = presets.first { it.id == "gemini" }.llm!!
        assertEquals("gemini-4-hydrogen", gemini.modelFor(ModelTier.RECOMMENDED)!!.id)
        assertEquals("minimal", (gemini.extrasFor("gemini-4-hydrogen")!!["reasoning_effort"] as kotlinx.serialization.json.JsonPrimitive).content)
        // Mistral has no "fast" tier: falls back to its recommended model
        assertEquals("mistral-small-latest", presets.first { it.id == "mistral" }.llm!!.modelFor(ModelTier.FAST)!!.id)
        assertEquals(ModelTier.RECOMMENDED, CleanupQuality.BALANCED.tier)
        assertNull(CleanupQuality.CUSTOM.tier)
    }

    @Test fun `config falls back to preset defaults`() {
        val groq = presets.first { it.id == "groq" }
        val empty = ProviderConfig()
        assertEquals(groq.baseUrl, empty.baseUrl(groq))
        assertEquals("whisper-large-v3-turbo", empty.sttModel(groq))
        val custom = ProviderConfig(baseUrl = "https://example.com/v1", sttModel = "whisper-large-v3", llmModel = " ")
        assertEquals("https://example.com/v1", custom.baseUrl(groq))
        assertEquals("whisper-large-v3", custom.sttModel(groq))
        assertEquals(groq.llm!!.defaultModel, custom.llmModel(groq))
        // the custom preset has no defaults, so nothing is set until the user types a model
        val customPreset = presets.first { it.custom }
        assertNull(empty.sttModel(customPreset))
        assertNull(empty.llmModel(customPreset))
        // providers without speech-to-text never report an STT model
        assertNull(ProviderConfig(sttModel = "x").sttModel(presets.first { it.id == "nvidia" }))
    }

    @Test fun `url rules`() {
        assertTrue(ProviderUrls.isValidBaseUrl("https://api.groq.com/openai/v1"))
        assertFalse(ProviderUrls.isValidBaseUrl("http://192.168.1.5:11434/v1"))
        assertFalse(ProviderUrls.isValidBaseUrl("https://"))
        assertFalse(ProviderUrls.isValidBaseUrl("api.groq.com"))
        assertEquals("https://a.b/v1/models", ProviderUrls.join("https://a.b/v1/", "/models"))
        assertEquals("https://a.b/v1beta/openai/chat/completions", ProviderUrls.join("https://a.b/v1beta/openai", "chat/completions"))
    }

    @Test fun `key masking never reveals more than the prefix and last four`() {
        assertEquals("gsk_…wxyz", SecretStore.mask("gsk_abcdefghijklmnopqrstuvwxyz"))
        assertEquals("sk-…7890", SecretStore.mask("sk-proj-abcdefghij1234567890"))
        assertEquals("nvapi-…cdef", SecretStore.mask("nvapi-XYZ0123456789abcdef"))
        assertEquals("…cdef", SecretStore.mask("nvapiXYZ0123456789abcdef"))
        assertEquals("…ab", SecretStore.mask("12345ab"))
        assertEquals("…TUVW", SecretStore.mask("AIzaSyABCDEFGHIJKLMNOPQRSTUVW")) // no separator: no prefix
    }
}
