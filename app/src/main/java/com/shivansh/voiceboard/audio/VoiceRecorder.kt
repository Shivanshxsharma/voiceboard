// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.audio

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How a recording ended. */
enum class StopReason { USER, SILENCE, MAX_LENGTH }

/** A finished recording: a WAV file in memory, already trimmed of leading/trailing silence. */
class Recording(val wav: ByteArray, val durationMs: Long, val heardSpeech: Boolean, val reason: StopReason) {
    /** Overwrites the audio so it doesn't linger in memory longer than needed. */
    fun wipe() = wav.fill(0)
}

/**
 * Records 16 kHz mono 16-bit PCM with [AudioRecord] in 20 ms frames. Audio only ever lives in memory.
 * Call [start], then [stop] (or let silence / max length stop it) and collect the result in [onFinished].
 */
class VoiceRecorder(
    private val context: Context,
    private val scope: CoroutineScope,
    private val silenceLimitMs: Int,
    private val maxMs: Int,
    /** Level 0..1 and elapsed ms, called on the recording thread about 50 times a second. */
    private val onLevel: (Float, Long) -> Unit,
    /** Called once, on the recording thread, with the result (or the error). */
    private val onFinished: (Result<Recording>) -> Unit,
) {
    private var job: Job? = null
    @Volatile private var stopReason: StopReason? = null
    @Volatile private var cancelled = false

    fun hasPermission() =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission") // checked in start()
    fun start() {
        check(job == null) { "already started" }
        if (!hasPermission()) {
            onFinished(Result.failure(SecurityException("no microphone permission")))
            return
        }
        job = scope.launch(Dispatchers.IO) {
            val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val record = try {
                AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, FRAME_SAMPLES * 2 * 10)
                )
            } catch (e: Exception) {
                onFinished(Result.failure(MicUnavailableException(e)))
                return@launch
            }
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                onFinished(Result.failure(MicUnavailableException(null)))
                return@launch
            }
            val vad = EnergyVad(silenceLimitMs = silenceLimitMs)
            val maxSamples = SAMPLE_RATE / 1000 * maxMs
            var pcm = ShortArray(SAMPLE_RATE * 10)
            var total = 0
            val frame = ShortArray(FRAME_SAMPLES)
            try {
                record.startRecording()
                if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING)
                    throw MicUnavailableException(null) // another app holds the mic
                while (isActive && stopReason == null && !cancelled) {
                    val n = record.read(frame, 0, FRAME_SAMPLES)
                    if (n < 0) throw MicUnavailableException(null)
                    if (n == 0) continue
                    if (total + n > pcm.size) pcm = pcm.copyOf(minOf(maxSamples + FRAME_SAMPLES, pcm.size * 2))
                    System.arraycopy(frame, 0, pcm, total, n)
                    total += n
                    if (vad.accept(frame, n)) stopReason = StopReason.SILENCE
                    if (total >= maxSamples) stopReason = StopReason.MAX_LENGTH
                    onLevel(vad.level, total * 1000L / SAMPLE_RATE)
                }
            } catch (e: Exception) {
                pcm.fill(0)
                frame.fill(0)
                onFinished(Result.failure(if (e is MicUnavailableException) e else MicUnavailableException(e)))
                return@launch
            } finally {
                runCatching { record.stop() }
                record.release()
            }
            if (cancelled) {
                pcm.fill(0); frame.fill(0)
                return@launch
            }
            val range = vad.trimRange(FRAME_SAMPLES, total)
            val wav = Wav.encode(pcm, SAMPLE_RATE, range)
            pcm.fill(0); frame.fill(0)
            onFinished(Result.success(Recording(wav, Wav.durationMs(wav, SAMPLE_RATE), vad.heardSpeech, stopReason ?: StopReason.USER)))
        }
    }

    /** Stops and delivers the recording through [onFinished]. */
    fun stop() {
        if (stopReason == null) stopReason = StopReason.USER
    }

    /** Stops and throws the audio away; [onFinished] is not called. */
    suspend fun cancel() {
        cancelled = true
        withContext(Dispatchers.IO) { job?.join() }
    }

    companion object {
        const val SAMPLE_RATE = Wav.SAMPLE_RATE
        const val FRAME_SAMPLES = SAMPLE_RATE / 1000 * EnergyVad.FRAME_MS
    }
}

class MicUnavailableException(cause: Throwable?) : Exception("microphone unavailable", cause)
