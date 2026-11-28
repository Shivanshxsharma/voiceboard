// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import com.shivansh.voiceboard.net.FlavorNetwork

/** Why a provider call failed. The settings UI and the keyboard turn these into friendly messages. */
enum class ProviderErrorKind {
    INVALID_KEY,      // 401 / 403, or a provider that reports a bad key some other way
    RATE_LIMITED,     // 429
    TIMEOUT,          // provider too slow
    NETWORK,          // no connection, DNS failure, connection reset…
    NOT_FOUND,        // 404: wrong base URL or unknown model
    BAD_REQUEST,      // other 4xx
    SERVER,           // 5xx
    NOT_SUPPORTED,    // e.g. the provider has no model list
    BAD_RESPONSE,     // 2xx but not what we expected
}

class ProviderException(
    val kind: ProviderErrorKind,
    val httpCode: Int? = null,
    /** Provider's own error text, shortened, with the API key scrubbed out. Safe to show. */
    val detail: String? = null,
) : Exception("$kind${httpCode?.let { " ($it)" } ?: ""}${detail?.let { ": $it" } ?: ""}")

/** Network calls made from settings: listing models and checking keys. */
interface ProviderGateway {
    /** Model IDs from `GET {baseUrl}/models`, sorted. */
    suspend fun listModels(baseUrl: String, apiKey: String?): Result<List<String>>

    /**
     * Checks that [apiKey] works, as the preset says ([ProviderPreset.keyTest]).
     * Returns the number of models seen for [KeyTest.MODELS], or null for [KeyTest.COMPLETION].
     */
    suspend fun testKey(preset: ProviderPreset, baseUrl: String, apiKey: String, llmModel: String?): Result<Int?>
}

object ProviderNetwork {
    /** Null in the offline flavor, which has no network code or permission. */
    val gateway: ProviderGateway? get() = FlavorNetwork.gateway
    val factory: ProviderFactory? get() = FlavorNetwork.factory
}
