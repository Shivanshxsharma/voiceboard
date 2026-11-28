// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.KeyTest
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.ProviderGateway
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.ProviderUrls
import com.shivansh.voiceboard.net.Http.bearer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class HttpProviderGateway(private val client: OkHttpClient) : ProviderGateway {

    override suspend fun listModels(baseUrl: String, apiKey: String?): Result<List<String>> = providerResult {
        val request = Request.Builder().url(ProviderUrls.join(baseUrl, "models")).bearer(apiKey).get().build()
        parseModelIds(Http.execute(client, request, apiKey))
    }

    override suspend fun testKey(preset: ProviderPreset, baseUrl: String, apiKey: String, llmModel: String?): Result<Int?> =
        providerResult {
            when (preset.keyTest) {
                KeyTest.MODELS -> listModels(baseUrl, apiKey).getOrThrow().size
                KeyTest.COMPLETION -> {
                    val model = llmModel?.takeIf { it.isNotBlank() }
                        ?: throw ProviderException(ProviderErrorKind.BAD_REQUEST, detail = "Set a text model first")
                    val messages = buildJsonArray { add(ChatCompletions.userMessage("Reply with OK.")) }
                    // any well-formed answer proves the key; the content itself may be empty with so few tokens
                    val response = ChatCompletions.send(client, baseUrl, apiKey, model, messages, 8, preset.llm?.extrasFor(model))
                    if (response["choices"] !is JsonArray)
                        throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No choices in the response")
                    null
                }
            }
        }

    companion object {
        /** `{"data":[{"id":"…"}]}` → sorted IDs. Gemini returns "models/…" IDs; the prefix is dropped. */
        fun parseModelIds(body: String): List<String> {
            val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject
                ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Model list is not JSON")
            val data = (root["data"] ?: root["models"]) as? JsonArray
                ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No model list in the response")
            return data.mapNotNull { item ->
                when (item) {
                    is JsonObject -> ((item["id"] ?: item["name"]) as? JsonPrimitive)?.contentOrNull
                    is JsonPrimitive -> item.contentOrNull
                    else -> null
                }
            }.map { it.removePrefix("models/") }.filter { it.isNotBlank() }.distinct().sorted()
        }
    }
}
