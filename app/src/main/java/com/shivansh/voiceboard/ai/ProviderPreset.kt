// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import android.content.Context
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import java.io.FileNotFoundException

/** How a provider turns audio into text. */
@Serializable
enum class SttMode {
    /** Whisper-style multipart `POST {base}/audio/transcriptions` (Groq, Mistral, most OpenAI-compatible APIs). */
    @SerialName("openai_transcriptions") OPENAI_TRANSCRIPTIONS,
    /** Base64 `input_audio` content part sent to `{base}/chat/completions` (Gemini). */
    @SerialName("chat_input_audio") CHAT_INPUT_AUDIO,
}

/** How "Test key" checks a key. */
@Serializable
enum class KeyTest {
    /** `GET {base}/models`. Only valid when the provider requires a key for that call. */
    @SerialName("models") MODELS,
    /** A tiny chat completion with the configured LLM model. */
    @SerialName("completion") COMPLETION,
}

@Serializable
data class SttCapability(
    val mode: SttMode,
    val defaultModel: String,
    val suggestedModels: List<String> = emptyList(),
    /** Audio container formats the provider documents as accepted, e.g. "wav", "flac". */
    val formats: List<String> = listOf("wav"),
    /** Request field that carries custom vocabulary: "prompt" (Whisper) or "context_bias" (Mistral). */
    val vocabularyField: String? = null,
    /** Can transcribe and clean up in one request (Gemini hears audio inside a chat request). */
    val singlePass: Boolean = false,
)

/** How a curated model is positioned. */
@Serializable
enum class ModelTier {
    @SerialName("fast") FAST,
    @SerialName("recommended") RECOMMENDED,
    @SerialName("best") BEST,
}

/** A model checked against the provider's docs, with its tier and request tweaks of its own. */
@Serializable
data class ModelChoice(
    val id: String,
    val tier: ModelTier,
    /** Merged over the provider's [LlmCapability.requestExtras] for this model only. */
    val extras: JsonObject? = null,
    /** Short note shown in the model picker, e.g. "free tier". */
    val note: String? = null,
)

@Serializable
data class LlmCapability(
    val defaultModel: String,
    val suggestedModels: List<String> = emptyList(),
    /** Curated cleanup models, used by the Fast / Balanced / Best quality presets. */
    val models: List<ModelChoice> = emptyList(),
    /**
     * Extra fields merged into every chat/completions request, e.g. to turn off "thinking" for speed.
     * If the provider rejects a request with these (HTTP 400), it is retried once without them.
     */
    val requestExtras: JsonObject? = null,
) {
    /** The curated model for [tier], falling back to the nearest tier this provider has. */
    fun modelFor(tier: ModelTier): ModelChoice? {
        val order = when (tier) {
            ModelTier.FAST -> listOf(ModelTier.FAST, ModelTier.RECOMMENDED, ModelTier.BEST)
            ModelTier.RECOMMENDED -> listOf(ModelTier.RECOMMENDED, ModelTier.FAST, ModelTier.BEST)
            ModelTier.BEST -> listOf(ModelTier.BEST, ModelTier.RECOMMENDED, ModelTier.FAST)
        }
        return order.firstNotNullOfOrNull { t -> models.firstOrNull { it.tier == t } }
    }

    /** Provider extras with [modelId]'s own extras on top. */
    fun extrasFor(modelId: String): JsonObject? {
        val own = models.firstOrNull { it.id == modelId }?.extras ?: return requestExtras
        return JsonObject((requestExtras ?: JsonObject(emptyMap())) + own)
    }
}

@Serializable
data class BaseUrlOption(val label: String, val url: String, val note: String? = null)

/** A provider preset, shipped in `assets/providers.json`. Everything here can be overridden by the user. */
@Serializable
data class ProviderPreset(
    val id: String,
    val name: String,
    /** Empty for the custom provider: the user must enter one. */
    val baseUrl: String,
    val baseUrlOptions: List<BaseUrlOption> = emptyList(),
    val stt: SttCapability? = null,
    val llm: LlmCapability? = null,
    val keyTest: KeyTest = KeyTest.MODELS,
    /** Whether `GET {base}/models` exists at all. */
    val listsModels: Boolean = true,
    val keyUrl: String? = null,
    val keyHint: String? = null,
    val privacyUrl: String? = null,
    val note: String? = null,
    val privacyNote: String? = null,
    val custom: Boolean = false,
    /** Date the defaults were last checked against the provider's docs. */
    val verified: String? = null,
) {
    val supportsStt get() = stt != null
    val supportsLlm get() = llm != null
}

@Serializable
data class ProviderPresetFile(val version: Int, val providers: List<ProviderPreset>)

object ProviderPresets {
    const val ASSET = "providers.json"

    internal val json = Json { ignoreUnknownKeys = true; isLenient = false }

    @Volatile private var cached: List<ProviderPreset>? = null

    /** Presets from the APK. Empty in builds without network support (the asset only ships in `standard`). */
    fun all(context: Context): List<ProviderPreset> = cached ?: synchronized(this) {
        cached ?: load(context).also { cached = it }
    }

    fun get(context: Context, id: String): ProviderPreset? = all(context).firstOrNull { it.id == id }

    private fun load(context: Context): List<ProviderPreset> = try {
        context.assets.open(ASSET).use { parse(it.reader().readText()) }
    } catch (_: FileNotFoundException) {
        emptyList()
    }

    fun parse(text: String): List<ProviderPreset> {
        val file = json.decodeFromString<ProviderPresetFile>(text)
        require(file.providers.map { it.id }.toSet().size == file.providers.size) { "duplicate provider id" }
        return file.providers
    }
}
