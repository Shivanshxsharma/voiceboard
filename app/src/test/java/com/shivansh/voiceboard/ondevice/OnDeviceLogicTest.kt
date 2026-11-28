// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ondevice

import com.shivansh.voiceboard.audio.Wav
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OnDeviceLogicTest {

    // ---------------- rule-based cleanup

    @Test fun `spec example`() {
        assertEquals("I'll reach at 6 pm.", RuleCleanup.clean("um so like I'll reach at 5, no wait, 6 pm"))
    }

    @Test fun `fillers go, real words stay`() {
        assertEquals("I think we should go.", RuleCleanup.clean("uh I think, you know, we should go"))
        assertEquals("Do you know him?", RuleCleanup.clean("do you know him?"))
        assertEquals("I like this plan.", RuleCleanup.clean("I like this plan"))
        assertEquals("What I mean is simple.", RuleCleanup.clean("what I mean is simple"))
        assertEquals("Kal meeting hai na.", RuleCleanup.clean("matlab kal meeting hai na"))
        assertEquals("Hello.", RuleCleanup.clean("hmm, hello."))
    }

    @Test fun `self corrections`() {
        assertEquals("Meet Rohan tomorrow.", RuleCleanup.clean("meet Rahul no wait Rohan tomorrow"))
        assertEquals("Send 20 copies.", RuleCleanup.clean("send 10, sorry I mean 20 copies"))
    }

    @Test fun `spoken punctuation and repeats`() {
        assertEquals("Hi Riya,\nAre you coming?", RuleCleanup.clean("hi Riya comma new line are you coming question mark"))
        assertEquals("I think the plan works.", RuleCleanup.clean("I I think the the plan works full stop"))
        assertEquals("That period of time.", RuleCleanup.clean("that period of time"))
    }

    @Test fun `capitals and the pronoun I`() {
        assertEquals("Ok. I'm sure.", RuleCleanup.clean("ok. i'm sure"))
        assertEquals("", RuleCleanup.clean("  um  "))
    }

    // ---------------- Devanagari → Hinglish

    @Test fun `common hindi words`() {
        val cases = mapOf(
            "करना" to "karna",
            "मिलता" to "milta",
            "आपका" to "aapka",
            "समझ" to "samajh",
            "कमल" to "kamal",
            "है" to "hai",
            "हैं" to "hain",
            "मैं" to "main",
            "नहीं" to "nahi",
            "में" to "mein",
            "हूँ" to "hoon",
            "कल" to "kal",
            "क्या" to "kya",
            "ज़रूर" to "zaroor",
            "पानी" to "paani",
        )
        cases.forEach { (deva, roman) -> assertEquals(roman, Transliterate.toRoman(deva), deva) }
    }

    @Test fun `sentences keep latin words, spacing and punctuation`() {
        assertEquals("yaar kal meeting hai na, to I'll be late.", Transliterate.toRoman("यार कल meeting है ना, तो I'll be late।"))
        assertEquals("plain English", Transliterate.toRoman("plain English"))
        assertEquals("2026", Transliterate.toRoman("२०२६"))
    }

    // ---------------- audio for Whisper

    @Test fun `wav to floats`() {
        val wav = Wav.encode(shortArrayOf(0, 16384, -32768, 32767), 16000)
        val f = WavReader.toFloats(wav)
        assertEquals(4, f.size)
        assertEquals(0f, f[0])
        assertEquals(0.5f, f[1])
        assertEquals(-1f, f[2])
        assertTrue(f[3] > 0.999f)
    }

    @Test fun `long audio is cut at the quietest moment, under 30 s each`() {
        val rate = 16000
        // 70 s of "speech" with a silent gap at 26.0-26.2 s and 52.0-52.2 s
        val samples = FloatArray(rate * 70) { i ->
            val t = i.toDouble() / rate
            if ((t in 26.0..26.2) || (t in 52.0..52.2)) 0f else (0.3 * kotlin.math.sin(i * 0.05)).toFloat()
        }
        val chunks = WavReader.chunks(samples, rate)
        assertEquals(3, chunks.size)
        chunks.forEach { assertTrue(it.size <= rate * 28, "chunk of ${it.size / rate} s") }
        assertEquals(samples.size, chunks.sumOf { it.size })
        // first cut lands inside the first gap
        assertTrue(chunks[0].size / rate.toDouble() in 26.0..26.2, "cut at ${chunks[0].size / rate.toDouble()} s")
        assertEquals(1, WavReader.chunks(FloatArray(rate * 20), rate).size)
    }

    // ---------------- model catalogue

    @Test fun `model catalogue is pinned and checksummed`() {
        assertEquals(listOf("whisper-tiny", "whisper-base", "whisper-small"), OnDeviceModels.all.map { it.id })
        OnDeviceModels.all.forEach { m ->
            assertEquals(40, m.revision.length, m.id)
            assertEquals(3, m.files.size)
            m.files.forEach { f ->
                assertEquals(64, f.sha256.length, f.name)
                assertTrue(f.name.startsWith(m.size + "-"))
                assertTrue(m.url(f).startsWith("https://huggingface.co/csukuangfj/sherpa-onnx-whisper-${m.size}/resolve/${m.revision}/"))
            }
        }
        assertTrue(OnDeviceModels.all.map { it.totalBytes }.zipWithNext().all { (a, b) -> a < b })
    }

    @Test fun `sha256 helper`() {
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            ModelStore.sha256(ByteArray(0).inputStream())
        )
    }
}
