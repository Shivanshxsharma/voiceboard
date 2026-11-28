// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FallbackAndPromptTest {
    private fun fail(kind: ProviderErrorKind) = Result.failure<String>(ProviderException(kind))

    @Test fun `first success wins and earlier failures are reported`() = runBlocking {
        val calls = mutableListOf<String>()
        val result = FallbackChain.run(listOf("groq", "mistral", "gemini"), { it }) { id ->
            calls += id
            if (id == "groq") fail(ProviderErrorKind.RATE_LIMITED) else Result.success("ok from $id")
        }.getOrThrow()
        assertEquals(listOf("groq", "mistral"), calls)
        assertEquals("ok from mistral", result.value)
        assertEquals("mistral", result.providerId)
        assertTrue(result.usedFallback)
        assertEquals(ProviderErrorKind.RATE_LIMITED, (result.failed.single().error as ProviderException).kind)
    }

    @Test fun `no fallback needed`() = runBlocking {
        val result = FallbackChain.run(listOf("groq", "mistral"), { it }) { Result.success(it) }.getOrThrow()
        assertEquals("groq", result.providerId)
        assertFalse(result.usedFallback)
    }

    @Test fun `all failing keeps every error in order`() = runBlocking {
        val e = FallbackChain.run(listOf("a", "b"), { it }) { id ->
            if (id == "a") fail(ProviderErrorKind.INVALID_KEY) else throw IllegalStateException("boom")
        }.exceptionOrNull()
        assertIs<AllProvidersFailedException>(e)
        assertEquals(listOf("a", "b"), e.attempts.map { it.providerId })
        assertEquals(ProviderErrorKind.INVALID_KEY, (e.primaryError as ProviderException).kind)
    }

    @Test fun `empty chain`(): Unit = runBlocking {
        assertIs<NoProviderException>(FallbackChain.run(emptyList<String>(), { it }) { Result.success(it) }.exceptionOrNull())
    }

    @Test fun `cancellation is never swallowed`() {
        assertFailsWith<CancellationException> {
            runBlocking {
                FallbackChain.run<String, String>(listOf("a", "b"), { it }) { throw CancellationException("user cancelled") }
            }
        }
        assertFailsWith<CancellationException> {
            runBlocking {
                FallbackChain.run(listOf("a", "b"), { it }) { Result.failure<String>(CancellationException("x")) }
            }
        }
    }

    @Test fun `order rules`() {
        val eligible = listOf("groq", "gemini", "mistral")
        assertEquals(listOf("gemini", "mistral", "groq"), FallbackChain.order("gemini", listOf("mistral"), eligible, fallback = true))
        assertEquals(listOf("gemini"), FallbackChain.order("gemini", listOf("mistral"), eligible, fallback = false))
        // a primary that is no longer usable (key removed) is skipped…
        assertEquals(listOf("groq", "gemini", "mistral"), FallbackChain.order("nvidia", emptyList(), eligible, fallback = true))
        // …and with fallback off nothing else is used in its place
        assertEquals(emptyList(), FallbackChain.order("nvidia", emptyList(), eligible, fallback = false))
        assertEquals(emptyList(), FallbackChain.order(null, emptyList(), emptyList(), fallback = true))
    }

    @Test fun `cleanup is skipped for short text and verbatim`() {
        assertFalse(CleanupPrompt.shouldClean("ok see you", CleanupStyle.CLEAN))
        assertTrue(CleanupPrompt.shouldClean("ok see you there", CleanupStyle.CLEAN))
        assertFalse(CleanupPrompt.shouldClean("um so like I'll reach at 5, no wait, 6 pm", CleanupStyle.VERBATIM))
        assertFalse(CleanupPrompt.shouldClean("   ", CleanupStyle.CLEAN))
    }

    @Test fun `prompt placeholders are filled`() {
        val prompt = CleanupPrompt.build(DictationPrefs(style = CleanupStyle.FORMAL, vocabulary = listOf("NSUT", " ", "DEBSOC")), "Gmail")
        assertFalse(prompt.contains('{'), prompt)
        assertTrue("Preserve these terms exactly: NSUT, DEBSOC" in prompt)
        assertTrue("Style: Formal" in prompt)
        assertTrue("Target app: Gmail." in prompt)
        assertTrue("written in Roman (Latin letters" in prompt)
        val bare = CleanupPrompt.build(DictationPrefs(hindiScript = HindiScript.DEVANAGARI), null)
        assertTrue("Preserve these terms exactly: (none)" in bare)
        assertTrue("Target app: unknown." in bare)
        assertTrue("written in Devanagari script" in bare)
        assertEquals("Style X for {APP_NAME}".replace("{APP_NAME}", "WhatsApp"),
            CleanupPrompt.build(DictationPrefs(customPrompt = "Style X for {APP_NAME}"), "WhatsApp"))
    }

    @Test fun `single pass answers are parsed`() {
        val r = CleanupPrompt.parseSinglePass("RAW: um so I'll reach at 5 no wait 6 pm\nCLEAN: I'll reach at 6 pm.")
        assertEquals("um so I'll reach at 5 no wait 6 pm", r.raw)
        assertEquals("I'll reach at 6 pm.", r.clean)
        val multi = CleanupPrompt.parseSinglePass("RAW: a\nb\nCLEAN: - milk\n- eggs")
        assertEquals("a\nb", multi.raw)
        assertEquals("- milk\n- eggs", multi.clean)
        val noMarkers = CleanupPrompt.parseSinglePass("I'll reach at 6 pm.")
        assertNull(noMarkers.raw)
        assertEquals("I'll reach at 6 pm.", noMarkers.clean)
    }

    @Test fun `model output cleaning`() {
        assertEquals("I'll reach at 6 pm.", ModelOutput.clean("<think>user wants…</think>\nI'll reach at 6 pm."))
        assertEquals("", ModelOutput.clean("<think>still thinking when tokens ran out"))
        assertEquals("Hello there.", ModelOutput.clean("\"Hello there.\""))
        assertEquals("Hello there.", ModelOutput.clean("“Hello there.”"))
        assertEquals("He said \"hi\" and \"bye\"", ModelOutput.clean("He said \"hi\" and \"bye\""))
        assertEquals("- milk\n- eggs", ModelOutput.clean("```text\n- milk\n- eggs\n```"))
        assertEquals("plain", ModelOutput.clean("```plain```"))
    }

    @Test fun `hinglish hints`() {
        val roman = SttHints.from(DictationPrefs(language = DictationPrefs.HINGLISH))
        assertNull(roman.languageHint) // "hi" would make Whisper write Devanagari
        assertEquals(SttHints.HINGLISH_PROMPT, roman.prompt)
        assertTrue(roman.scriptNote!!.contains("Roman"))
        val deva = SttHints.from(DictationPrefs(language = DictationPrefs.HINGLISH, hindiScript = HindiScript.DEVANAGARI))
        assertEquals("hi", deva.languageHint)
        assertEquals(SttHints(null, null, null), SttHints.from(DictationPrefs()))
        assertEquals("en", SttHints.from(DictationPrefs(language = "en")).languageHint)
    }
}
