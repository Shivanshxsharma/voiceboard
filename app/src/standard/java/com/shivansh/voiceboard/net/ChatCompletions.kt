// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.ProviderUrls
import com.shivansh.voiceboard.net.Http.bearer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** `POST {base}/chat/completions` for every OpenAI-compatible provider (including Gemini). */
internal object ChatCompletions {
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /**
     * Sends the request and returns the parsed response object. [extras] (e.g. "turn thinking off")
     * are merged in; if the provider answers 400 to that, the request is retried once without them,
     * so an unsupported tweak can never break dictation.
     */
    suspend fun send(
        client: OkHttpClient,
        baseUrl: String,
        apiKey: String,
        model: String,
        messages: JsonArray,
        maxTokens: Int,
        extras: JsonObject?,
    ): JsonObject {
        suspend fun attempt(withExtras: Boolean): JsonObject {
            val body = buildJsonObject {
                put("model", model)
                put("messages", messages)
                put("max_tokens", maxTokens)
                put("stream", false)
                if (withExtras) extras?.forEach { (k, v) -> if (k !in RESERVED) put(k, v) }
            }
            val request = Request.Builder()
                .url(ProviderUrls.join(baseUrl, "chat/completions"))
                .bearer(apiKey)
                .post(body.toString().toRequestBody(JSON))
                .build()
            val text = Http.execute(client, request, apiKey)
            return runCatching { Http.json.parseToJsonElement(text) }.getOrNull() as? JsonObject
                ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Response is not JSON")
        }
        return try {
            attempt(withExtras = true)
        } catch (e: ProviderException) {
            if (e.kind == ProviderErrorKind.BAD_REQUEST && !extras.isNullOrEmpty()) attempt(withExtras = false) else throw e
        }
    }

    /** Text of the first choice. Handles string content and the array-of-parts form. */
    fun content(response: JsonObject): String {
        val choices = response["choices"] as? JsonArray
            ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No choices in the response")
        val message = (choices.firstOrNull() as? JsonObject)?.get("message") as? JsonObject
            ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No message in the response")
        return when (val c: JsonElement? = message["content"]) {
            is JsonPrimitive -> c.contentOrNull.orEmpty()
            is JsonArray -> c.joinToString("") { part ->
                ((part as? JsonObject)?.get("text") as? JsonPrimitive)?.contentOrNull.orEmpty()
            }
            else -> ""
        }
    }

    fun systemMessage(text: String) = buildJsonObject { put("role", "system"); put("content", text) }
    fun userMessage(text: String) = buildJsonObject { put("role", "user"); put("content", text) }

    private val RESERVED = setOf("model", "messages", "max_tokens", "stream")
}
