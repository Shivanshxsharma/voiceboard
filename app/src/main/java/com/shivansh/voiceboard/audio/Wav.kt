// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.audio

/** Minimal PCM WAV (RIFF) writer: 16-bit little-endian, mono by default. */
object Wav {
    const val MIME = "audio/wav"
    const val HEADER_SIZE = 44
    /** The rate VoiceBoard records at (what Whisper expects). */
    const val SAMPLE_RATE = 16_000

    /** Wraps [pcm] samples [range] into a complete WAV file. */
    fun encode(pcm: ShortArray, sampleRate: Int, range: IntRange = pcm.indices, channels: Int = 1): ByteArray {
        val count = if (range.isEmpty()) 0 else range.last - range.first + 1
        val dataBytes = count * 2
        val out = ByteArray(HEADER_SIZE + dataBytes)
        fun str(at: Int, s: String) = s.forEachIndexed { i, c -> out[at + i] = c.code.toByte() }
        fun int(at: Int, v: Int) { for (i in 0..3) out[at + i] = (v ushr (8 * i)).toByte() }
        fun short(at: Int, v: Int) { out[at] = v.toByte(); out[at + 1] = (v ushr 8).toByte() }
        str(0, "RIFF"); int(4, 36 + dataBytes); str(8, "WAVE")
        str(12, "fmt "); int(16, 16); short(20, 1); short(22, channels)
        int(24, sampleRate); int(28, sampleRate * channels * 2); short(32, channels * 2); short(34, 16)
        str(36, "data"); int(40, dataBytes)
        var p = HEADER_SIZE
        if (count > 0) for (i in range) {
            val s = pcm[i].toInt()
            out[p++] = s.toByte(); out[p++] = (s shr 8).toByte()
        }
        return out
    }

    fun durationMs(wav: ByteArray, sampleRate: Int, channels: Int = 1): Long =
        ((wav.size - HEADER_SIZE).coerceAtLeast(0) / (2L * channels)) * 1000 / sampleRate
}
