// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The user's settings for one provider. Null fields fall back to the preset's defaults. */
@Serializable
data class ProviderConfig(
    val enabled: Boolean = false,
    val baseUrl: String? = null,
    val sttModel: String? = null,
    val llmModel: String? = null,
    /** Model IDs from the last successful "Fetch models", for the pickers. */
    val fetchedModels: List<String> = emptyList(),
) {
    fun baseUrl(preset: ProviderPreset): String = baseUrl?.takeIf { it.isNotBlank() } ?: preset.baseUrl
    fun sttModel(preset: ProviderPreset): String? =
        preset.stt?.let { sttModel?.takeIf { m -> m.isNotBlank() } ?: it.defaultModel.takeIf { m -> m.isNotBlank() } }
    fun llmModel(preset: ProviderPreset): String? =
        preset.llm?.let { llmModel?.takeIf { m -> m.isNotBlank() } ?: it.defaultModel.takeIf { m -> m.isNotBlank() } }
}

/** Which provider does what. Values are provider IDs, or the special values below. */
@Serializable
data class VoiceRouting(
    val sttProvider: String? = null,
    val cleanupProvider: String? = null,
    /** If the chosen provider fails (bad key, 429, timeout…), try the others. */
    val fallback: Boolean = true,
    /** Order in which other providers are tried. Providers not listed come last. */
    val sttOrder: List<String> = emptyList(),
    val cleanupOrder: List<String> = emptyList(),
    /** Gemini only: transcribe and clean up in one request. */
    val singlePass: Boolean = false,
    /** Which curated cleanup model to use; CUSTOM = each provider's own model setting. */
    val cleanupQuality: CleanupQuality = CleanupQuality.BALANCED,
) {
    companion object {
        const val ON_DEVICE = "on_device"
        const val NO_CLEANUP = "none"
        /** Rule-based cleanup on the phone (fillers, self-corrections, punctuation); no LLM. */
        const val RULES = "rules"
    }
}

@Serializable
enum class CleanupQuality(val tier: ModelTier?) {
    @SerialName("fast") FAST(ModelTier.FAST),
    @SerialName("balanced") BALANCED(ModelTier.RECOMMENDED),
    @SerialName("best") BEST(ModelTier.BEST),
    @SerialName("custom") CUSTOM(null),
}

/** URL helpers shared by the settings UI and the network layer. */
object ProviderUrls {
    /** Joins a base URL and a path without doubling or dropping slashes. */
    fun join(base: String, path: String): String = base.trim().trimEnd('/') + "/" + path.trimStart('/')

    /** Only https is allowed, so keys and audio are never sent in clear text. */
    fun isValidBaseUrl(url: String): Boolean {
        val u = url.trim()
        if (!u.startsWith("https://", ignoreCase = true)) return false
        val host = u.substring(8).substringBefore('/').substringBefore('?')
        return host.isNotEmpty() && !host.contains(' ')
    }
}
