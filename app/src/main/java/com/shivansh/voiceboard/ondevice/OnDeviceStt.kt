// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ondevice

import android.content.Context
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.SttProvider
import com.shivansh.voiceboard.ai.VoiceRouting
import com.shivansh.voiceboard.audio.EnergyVad
import com.shivansh.voiceboard.audio.Wav
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Speech-to-text on the phone with sherpa-onnx + Whisper. No network, works in airplane mode.
 * The recognizer is loaded once and kept while the keyboard runs (loading takes about a second).
 */
class OnDeviceStt private constructor(private val context: Context) : SttProvider {
    override val id = VoiceRouting.ON_DEVICE

    private val lock = Mutex()
    private var recognizer: OfflineRecognizer? = null
    private var loadedKey: String? = null

    /** Loads [model] in the background so it's ready when the user stops speaking. */
    suspend fun preload(model: OnDeviceModel, language: String?) = withContext(Dispatchers.Default) {
        lock.withLock { recognizerFor(model, language) }
    }

    /** Uses the model set by [use]; [languageHint] is an ISO-639-1 code or null for auto-detect. */
    override suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        languageHint: String?,
        prompt: String?,
        vocabulary: List<String>,
    ): Result<String> = withContext(Dispatchers.Default) {
        val model = current ?: return@withContext Result.failure(
            ProviderException(ProviderErrorKind.NOT_FOUND, detail = "No on-device model installed")
        )
        try {
            val samples = WavReader.toFloats(audio)
            val text = lock.withLock {
                val r = recognizerFor(model, languageHint)
                WavReader.chunks(samples).joinToString(" ") { chunk ->
                    val stream = r.createStream()
                    try {
                        stream.acceptWaveform(chunk, Wav.SAMPLE_RATE)
                        r.decode(stream)
                        r.getResult(stream).text.trim()
                    } finally {
                        stream.release()
                    }
                }
            }
            samples.fill(0f)
            val clean = text.replace(Regex("\\s+"), " ").trim()
            if (clean.isEmpty()) Result.failure(ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty transcript"))
            else Result.success(clean)
        } catch (e: OutOfMemoryError) {
            release()
            Result.failure(ProviderException(ProviderErrorKind.SERVER, detail = "Not enough memory for this model"))
        } catch (e: Exception) {
            Result.failure(ProviderException(ProviderErrorKind.SERVER, detail = e.javaClass.simpleName))
        }
    }

    private fun recognizerFor(model: OnDeviceModel, language: String?): OfflineRecognizer {
        val lang = language?.takeIf { it.length == 2 }.orEmpty() // "" = Whisper detects the language
        val key = "${model.id}/$lang"
        recognizer?.let { if (loadedKey == key) return it }
        val dir = OnDeviceModels.dir(context, model)
        fun path(role: ModelFile.Role) = File(dir, model.file(role).name).absolutePath
        val config = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = Wav.SAMPLE_RATE, featureDim = 80),
            modelConfig = OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = path(ModelFile.Role.ENCODER),
                    decoder = path(ModelFile.Role.DECODER),
                    language = lang,
                    task = "transcribe",
                ),
                tokens = path(ModelFile.Role.TOKENS),
                numThreads = threads(),
                debug = false,
                provider = "cpu",
                modelType = "whisper",
            ),
        )
        val existing = recognizer
        if (existing != null && loadedKey?.substringBefore('/') == model.id) {
            // same model, other language: just switch the config instead of reloading the weights
            existing.setConfig(config)
            loadedKey = key
            return existing
        }
        existing?.release()
        recognizer = null
        return OfflineRecognizer(null, config).also { recognizer = it; loadedKey = key }
    }

    /** Frees the model's memory (it is reloaded on the next dictation). */
    fun release() {
        recognizer?.release()
        recognizer = null
        loadedKey = null
    }

    @Volatile private var current: OnDeviceModel? = null

    /** The model to use, or null if none is installed / chosen. A different model is loaded on next use. */
    fun use(model: OnDeviceModel?) {
        current = model
    }

    val model get() = current

    companion object {
        @Volatile private var instance: OnDeviceStt? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: OnDeviceStt(context.applicationContext).also { instance = it }
        }

        /** Whisper decodes at most 30 s at a time; use the big cores but leave the UI thread room. */
        private fun threads() = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
    }
}

/** WAV bytes → float samples, and splitting into Whisper-sized pieces at quiet moments. */
object WavReader {
    /** 16-bit mono PCM WAV (as written by [Wav]) to floats in -1..1. */
    fun toFloats(wav: ByteArray): FloatArray {
        val start = Wav.HEADER_SIZE
        val count = (wav.size - start) / 2
        return FloatArray(count) { i ->
            val lo = wav[start + 2 * i].toInt() and 0xff
            val hi = wav[start + 2 * i + 1].toInt()
            ((hi shl 8) or lo).toShort() / 32768f
        }
    }

    /**
     * Whisper only hears 30 s at once. Longer audio is cut into pieces of at most [maxSeconds],
     * each cut placed at the quietest 20 ms frame in the last [searchSeconds] of the piece.
     */
    fun chunks(samples: FloatArray, sampleRate: Int = Wav.SAMPLE_RATE, maxSeconds: Int = 28, searchSeconds: Int = 4): List<FloatArray> {
        val max = sampleRate * maxSeconds
        if (samples.size <= max) return listOf(samples)
        val frame = sampleRate / 1000 * EnergyVad.FRAME_MS
        val out = mutableListOf<FloatArray>()
        var start = 0
        while (samples.size - start > max) {
            val searchFrom = start + max - sampleRate * searchSeconds
            var bestCut = start + max
            var bestEnergy = Double.MAX_VALUE
            var f = searchFrom
            while (f + frame <= start + max) {
                var e = 0.0
                for (i in f until f + frame) e += samples[i] * samples[i]
                if (e < bestEnergy) { bestEnergy = e; bestCut = f + frame / 2 }
                f += frame
            }
            out += samples.copyOfRange(start, bestCut)
            start = bestCut
        }
        out += samples.copyOfRange(start, samples.size)
        return out
    }
}
