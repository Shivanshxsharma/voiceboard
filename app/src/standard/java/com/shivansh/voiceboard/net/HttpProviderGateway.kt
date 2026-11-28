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
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class HttpProviderGateway(private val client: OkHttpClient) : ProviderGateway {

    override suspend fun listModels(baseUrl: String, apiKey: String?): Result<List<String>> = runCatchingProvider {
        val request = Request.Builder().url(ProviderUrls.join(baseUrl, "models")).bearer(apiKey).get().build()
        parseModelIds(Http.execute(client, request, apiKey))
    }

    override suspend fun testKey(preset: ProviderPreset, baseUrl: String, apiKey: String, llmModel: String?): Result<Int?> =
        runCatchingProvider {
            when (preset.keyTest) {
                KeyTest.MODELS -> listModels(baseUrl, apiKey).getOrThrow().size
                KeyTest.COMPLETION -> {
                    val model = llmModel?.takeIf { it.isNotBlank() }
                        ?: throw ProviderException(ProviderErrorKind.BAD_REQUEST, detail = "Set a text model first")
                    val body = buildJsonObject {
                        put("model", model)
                        putJsonArray("messages") {
                            addJsonObject { put("role", "user"); put("content", "Reply with OK.") }
                        }
                        put("max_tokens", 8)
                        put("stream", false)
                        // GLM models think before answering by default; not needed for a key check
                        if (preset.id == "zai") putJsonObject("thinking") { put("type", "disabled") }
                    }
                    val request = Request.Builder()
                        .url(ProviderUrls.join(baseUrl, "chat/completions"))
                        .bearer(apiKey)
                        .post(body.toString().toRequestBody(JSON))
                        .build()
                    val response = Http.execute(client, request, apiKey)
                    val root = runCatching { Http.json.parseToJsonElement(response) }.getOrNull() as? JsonObject
                    if (root?.get("choices") !is JsonArray)
                        throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No choices in the response")
                    null
                }
            }
        }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()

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

        private suspend fun <T> runCatchingProvider(block: suspend () -> T): Result<T> = try {
            Result.success(block())
        } catch (e: ProviderException) {
            Result.failure(e)
        } catch (e: IllegalArgumentException) {
            // e.g. OkHttp rejecting a malformed URL
            Result.failure(ProviderException(ProviderErrorKind.BAD_REQUEST, detail = "Invalid address"))
        }
    }
}
