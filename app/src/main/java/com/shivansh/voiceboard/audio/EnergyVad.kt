// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.audio

import kotlin.math.max
import kotlin.math.sqrt

/**
 * Simple energy-based voice activity detection on 16-bit PCM frames (20 ms each).
 *
 * - The noise floor is learned from the quietest recent frames, so it adapts to a noisy room.
 * - A frame is speech when it is clearly louder than the floor (and above an absolute minimum).
 * - After speech has started, [silenceLimitMs] of continuous non-speech ends the recording.
 * - The first and last speech frames are remembered so leading/trailing silence can be trimmed.
 */
class EnergyVad(
    private val frameMs: Int = FRAME_MS,
    /** 0 = never stop on silence. */
    private val silenceLimitMs: Int = 2500,
) {
    var frames = 0; private set
    var firstSpeechFrame = -1; private set
    var lastSpeechFrame = -1; private set
    val heardSpeech get() = firstSpeechFrame >= 0

    private var noiseFloor = -1.0
    private var silentRunMs = 0

    /** 0..1 loudness of the last frame, for the level meter. */
    var level = 0f; private set

    /** Feeds one frame; returns true when the silence limit was reached (time to stop). */
    fun accept(frame: ShortArray, length: Int = frame.size): Boolean {
        val rms = rms(frame, length)
        level = (rms / 0.25).coerceIn(0.0, 1.0).toFloat().let { sqrt(it) } // sqrt makes quiet speech visible

        // track the floor: drop fast to quieter frames, rise slowly so speech doesn't become "noise"
        noiseFloor = when {
            noiseFloor < 0 -> rms
            rms < noiseFloor -> rms
            else -> noiseFloor + (rms - noiseFloor) * 0.002
        }
        val threshold = max(noiseFloor * SPEECH_RATIO, MIN_SPEECH_RMS)
        val speech = frames >= WARMUP_FRAMES && rms > threshold
        if (speech) {
            if (firstSpeechFrame < 0) firstSpeechFrame = frames
            lastSpeechFrame = frames
            silentRunMs = 0
        } else if (heardSpeech) {
            silentRunMs += frameMs
        }
        frames++
        return silenceLimitMs > 0 && heardSpeech && silentRunMs >= silenceLimitMs
    }

    /** Sample range to keep: speech plus [padMs] on each side. Everything if no speech was found. */
    fun trimRange(samplesPerFrame: Int, totalSamples: Int, padMs: Int = 300): IntRange {
        if (!heardSpeech) return 0 until totalSamples
        val padFrames = padMs / frameMs
        val start = max(0, firstSpeechFrame - padFrames) * samplesPerFrame
        val end = minOf(totalSamples, (lastSpeechFrame + 1 + padFrames) * samplesPerFrame)
        return start until end
    }

    companion object {
        const val FRAME_MS = 20
        /** Speech must be this many times louder than the noise floor… */
        const val SPEECH_RATIO = 3.0
        /** …and above this absolute RMS (full scale = 1.0), so a silent room doesn't count tiny noises. */
        const val MIN_SPEECH_RMS = 0.012
        /** The first 100 ms only teach the noise floor (mic start-up clicks). */
        const val WARMUP_FRAMES = 5

        fun rms(frame: ShortArray, length: Int = frame.size): Double {
            if (length == 0) return 0.0
            var sum = 0.0
            for (i in 0 until length) {
                val s = frame[i] / 32768.0
                sum += s * s
            }
            return sqrt(sum / length)
        }
    }
}
