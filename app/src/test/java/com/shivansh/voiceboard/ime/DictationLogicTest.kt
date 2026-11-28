// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.shivansh.voiceboard.audio.EnergyVad
import com.shivansh.voiceboard.audio.Wav
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DictationLogicTest {
    private val frame = 320 // 20 ms at 16 kHz
    private val rnd = Random(42)

    private fun noise(amplitude: Int) = ShortArray(frame) { (rnd.nextInt(-amplitude, amplitude + 1)).toShort() }
    private fun tone(amplitude: Int, offset: Int) = ShortArray(frame) { i -> (amplitude * sin(2 * PI * 220 * (offset + i) / 16000.0)).toInt().toShort() }

    // ---------------- VAD

    @Test fun `silence after speech stops the recording`() {
        val vad = EnergyVad(silenceLimitMs = 1000)
        repeat(25) { assertFalse(vad.accept(noise(60))) }                  // 0.5 s quiet room
        repeat(50) { assertFalse(vad.accept(tone(8000, it * frame))) }     // 1 s speech
        var stoppedAfter = -1
        for (i in 0 until 100) if (vad.accept(noise(60))) { stoppedAfter = i; break }
        assertTrue(vad.heardSpeech)
        assertEquals(25, vad.firstSpeechFrame)
        assertEquals(74, vad.lastSpeechFrame)
        assertEquals(49, stoppedAfter) // 50 silent frames = 1000 ms
    }

    @Test fun `a quiet room never counts as speech or stops early`() {
        val vad = EnergyVad(silenceLimitMs = 500)
        repeat(300) { assertFalse(vad.accept(noise(200))) }
        assertFalse(vad.heardSpeech)
    }

    @Test fun `a noisy room raises the bar for speech`() {
        val vad = EnergyVad(silenceLimitMs = 0)
        repeat(50) { vad.accept(noise(3000)) }   // loud fan
        vad.accept(tone(2500, 0))                // speech quieter than the noise
        assertFalse(vad.heardSpeech)
        vad.accept(tone(20000, 0))
        assertTrue(vad.heardSpeech)
    }

    @Test fun `silence limit 0 never auto-stops`() {
        val vad = EnergyVad(silenceLimitMs = 0)
        repeat(10) { vad.accept(noise(50)) }
        repeat(20) { vad.accept(tone(8000, it * frame)) }
        repeat(500) { assertFalse(vad.accept(noise(50))) }
    }

    @Test fun `trim keeps speech plus padding`() {
        val vad = EnergyVad(silenceLimitMs = 0)
        repeat(100) { vad.accept(noise(50)) }
        repeat(50) { vad.accept(tone(8000, it * frame)) }
        repeat(100) { vad.accept(noise(50)) }
        val range = vad.trimRange(frame, 250 * frame, padMs = 300)
        assertEquals((100 - 15) * frame, range.first)
        assertEquals((150 + 15) * frame - 1, range.last)
        // no speech: keep everything
        val quiet = EnergyVad()
        repeat(10) { quiet.accept(noise(10)) }
        assertEquals(0 until 10 * frame, quiet.trimRange(frame, 10 * frame))
    }

    // ---------------- WAV

    @Test fun `wav header and samples`() {
        val pcm = ShortArray(16000) { (it % 100).toShort() }
        val wav = Wav.encode(pcm, 16000, 1000 until 9000)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVE", String(wav, 8, 4))
        assertEquals("data", String(wav, 36, 4))
        assertEquals(36 + 16000, b.getInt(4))
        assertEquals(1, b.getShort(20).toInt())      // PCM
        assertEquals(1, b.getShort(22).toInt())      // mono
        assertEquals(16000, b.getInt(24))
        assertEquals(32000, b.getInt(28))            // byte rate
        assertEquals(16, b.getShort(34).toInt())     // bits
        assertEquals(16000, b.getInt(40))            // 8000 samples * 2
        assertEquals(0, b.getShort(44).toInt())      // sample 1000 = 1000 % 100
        assertEquals(1, b.getShort(46).toInt())
        assertEquals(500L, Wav.durationMs(wav, 16000))
        assertEquals(44, Wav.encode(pcm, 16000, IntRange.EMPTY).size)
    }

    @Test fun `negative samples are little endian twos complement`() {
        val wav = Wav.encode(shortArrayOf(-2, Short.MIN_VALUE), 16000)
        val b = ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(-2, b.getShort(44).toInt())
        assertEquals(Short.MIN_VALUE, b.getShort(46))
    }

    // ---------------- inserting text at the cursor

    @Test fun `spacing`() {
        assertEquals("I'll reach at 6 pm.", TextInsertion.prepare("I'll reach at 6 pm.", ""))
        assertEquals(" I'll reach at 6 pm.", TextInsertion.prepare("I'll reach at 6 pm.", "Okay."))
        assertEquals("I'll reach at 6 pm.", TextInsertion.prepare("I'll reach at 6 pm.", "Okay. "))
        assertEquals("I'll reach.", TextInsertion.prepare("I'll reach.", "line one\n"))
        assertEquals(", and then lunch", TextInsertion.prepare(", and then lunch", "Meeting at 5"))
        assertEquals("hello", TextInsertion.prepare("hello", "(")) // no space after an opening bracket
        assertEquals("", TextInsertion.prepare("   ", "abc"))
    }

    @Test fun `capitals follow the sentence`() {
        assertEquals("Okay see you", TextInsertion.prepare("okay see you", null))
        assertEquals("Okay see you", TextInsertion.prepare("okay see you", "Done! "))
        assertEquals(" see you there", TextInsertion.prepare("See you there", "Okay, I will"))
        // never lowercase "I", acronyms, mixed case words or vocabulary terms
        assertEquals(" I'll be late", TextInsertion.prepare("I'll be late", "yaar"))
        assertEquals(" NSUT is far", TextInsertion.prepare("NSUT is far", "and"))
        assertEquals(" iPhone broke", TextInsertion.prepare("iPhone broke", "my"))
        assertEquals(" Shivansh said hi", TextInsertion.prepare("Shivansh said hi", "and", listOf("Shivansh")))
    }

    // ---------------- where cloud voice is allowed

    @Test fun `password fields`() {
        val text = InputType.TYPE_CLASS_TEXT
        assertTrue(FieldRules.isPassword(text or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(FieldRules.isPassword(text or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertTrue(FieldRules.isPassword(text or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertTrue(FieldRules.isPassword(InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD))
        assertFalse(FieldRules.isPassword(text or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(FieldRules.isPassword(text or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertFalse(FieldRules.isPassword(InputType.TYPE_CLASS_NUMBER))
    }

    @Test fun `incognito flag`() {
        assertTrue(FieldRules.isIncognito(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_SEND))
        assertFalse(FieldRules.isIncognito(EditorInfo.IME_ACTION_SEND))
    }
}
