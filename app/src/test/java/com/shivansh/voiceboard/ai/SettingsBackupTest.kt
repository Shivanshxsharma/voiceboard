// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SettingsBackupTest {
    private val json = Json { prettyPrint = true; encodeDefaults = true }

    private val sample = SettingsExport(
        providers = mapOf("groq" to ProviderConfig(enabled = true, llmModel = "openai/gpt-oss-20b", fetchedModels = listOf("a", "b"))),
        routing = VoiceRouting(sttProvider = "groq", cleanupProvider = VoiceRouting.RULES, fallback = false, sttOrder = listOf("groq", "mistral")),
        dictation = DictationPrefs(
            style = CleanupStyle.FORMAL, language = DictationPrefs.HINGLISH, vocabulary = listOf("NSUT", "DEBSOC"),
            perAppStyles = mapOf("com.whatsapp" to CleanupStyle.CASUAL), keepHistory = true, onDevicePrivateFields = true,
        ),
        gifRating = "g",
    )

    @Test fun `round trip without keys`() {
        val text = json.encodeToString(SettingsExport.serializer(), sample)
        assertFalse("keys\": {" in text) // keys left out unless asked for
        assertEquals(sample, SettingsBackup.parse(text))
    }

    @Test fun `keys only when included`() {
        val withKeys = sample.copy(keys = mapOf("groq" to "gsk_abc"))
        val parsed = SettingsBackup.parse(json.encodeToString(SettingsExport.serializer(), withKeys))
        assertEquals("gsk_abc", parsed.keys!!["groq"])
        assertNull(SettingsBackup.parse(json.encodeToString(SettingsExport.serializer(), sample)).keys)
    }

    @Test fun `older or partial files still import`() {
        val minimal = """{"format":"voiceboard-settings","version":1,"dictation":{"style":"casual"},"futureField":42}"""
        val parsed = SettingsBackup.parse(minimal)
        assertEquals(CleanupStyle.CASUAL, parsed.dictation.style)
        assertTrue(parsed.providers.isEmpty())
        assertEquals(VoiceBoardSettings.DEFAULT_GIF_RATING, parsed.gifRating)
    }

    @Test fun `other files are rejected`() {
        assertFailsWith<IllegalArgumentException> { SettingsBackup.parse("""{"format":"heliboard","version":1}""") }
        assertFailsWith<IllegalArgumentException> { SettingsBackup.parse("not json") }
        assertFailsWith<IllegalArgumentException> { SettingsBackup.parse("[1,2,3]") }
    }

    @Test fun `per-app style`() {
        val prefs = DictationPrefs(style = CleanupStyle.CLEAN, perAppStyles = mapOf("com.google.android.gm" to CleanupStyle.FORMAL))
        assertEquals(CleanupStyle.FORMAL, prefs.styleFor("com.google.android.gm"))
        assertEquals(CleanupStyle.CLEAN, prefs.styleFor("com.whatsapp"))
        assertEquals(CleanupStyle.CLEAN, prefs.styleFor(null))
    }

    @Test fun `prefs saved before phase 7 still load`() {
        val old = """{"style":"formal","language":"hi","micMode":"hold","silenceSeconds":4.0}"""
        val prefs = Json { ignoreUnknownKeys = true }.decodeFromString(DictationPrefs.serializer(), old)
        assertEquals(CleanupStyle.FORMAL, prefs.style)
        assertFalse(prefs.keepHistory) // history stays off unless switched on
        assertTrue(prefs.perAppStyles.isEmpty())
    }
}
