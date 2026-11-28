// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.LlmProvider
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.ProviderUrls
import com.shivansh.voiceboard.ai.SttProvider
import com.shivansh.voiceboard.net.Http.bearer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Chat-completions cleanup for any OpenAI-compatible provider, configured by data. */
class OpenAiCompatibleLlmProvider(
    override val id: String,
    private val baseUrl: String,
    private val apiKey: String,
    /** Request tweaks for a model (the provider's, plus the curated model's own). */
    private val extrasFor: (String) -> JsonObject?,
    private val client: OkHttpClient,
) : LlmProvider {

    override suspend fun complete(system: String, user: String, model: String, maxTokens: Int): Result<String> = providerResult {
        val messages = buildJsonArray {
            if (system.isNotBlank()) add(ChatCompletions.systemMessage(system))
            add(ChatCompletions.userMessage(user))
        }
        ChatCompletions.content(ChatCompletions.send(client, baseUrl, apiKey, model, messages, maxTokens, extrasFor(model)))
    }

    override suspend fun listModels(): Result<List<String>> = HttpProviderGateway(client).listModels(baseUrl, apiKey)
}

/**
 * Whisper-style `POST {base}/audio/transcriptions` (Groq, Mistral, custom). Multipart with `file`,
 * `model`, optional `language`, and the custom vocabulary as `prompt` (Whisper) or repeated
 * `context_bias` fields (Mistral).
 */
class OpenAiCompatibleSttProvider(
    override val id: String,
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val vocabularyField: String?,
    client: OkHttpClient,
) : SttProvider {
    // uploads take longer than a chat request; a 3-minute WAV is about 5.8 MB
    private val client = client.newBuilder().callTimeout(STT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(STT_TIMEOUT_SECONDS, TimeUnit.SECONDS).writeTimeout(STT_TIMEOUT_SECONDS, TimeUnit.SECONDS).build()

    override suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        languageHint: String?,
        prompt: String?,
        vocabulary: List<String>,
    ): Result<String> = providerResult {
        val terms = vocabulary.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("file", "audio.${extensionFor(mimeType)}", audio.toRequestBody(mimeType.toMediaTypeOrNull()))
            .addFormDataPart("model", model)
        languageHint?.takeIf { it.isNotBlank() }?.let { form.addFormDataPart("language", it) }
        when (vocabularyField) {
            "context_bias" -> terms.take(MAX_CONTEXT_BIAS).forEach { form.addFormDataPart("context_bias", it) }
            else -> whisperPrompt(prompt, terms)?.let { form.addFormDataPart("prompt", it) }
        }
        val request = Request.Builder()
            .url(ProviderUrls.join(baseUrl, "audio/transcriptions"))
            .bearer(apiKey)
            .post(form.build())
            .build()
        parseTranscript(Http.execute(this.client, request, apiKey))
    }

    companion object {
        const val STT_TIMEOUT_SECONDS = 60L
        const val MAX_CONTEXT_BIAS = 100
        /** Whisper reads at most 224 prompt tokens; ~3 characters per token keeps us safely under. */
        const val MAX_PROMPT_CHARS = 600

        fun whisperPrompt(prompt: String?, terms: List<String>): String? {
            val parts = listOfNotNull(prompt?.trim()?.takeIf { it.isNotEmpty() }, terms.takeIf { it.isNotEmpty() }?.joinToString(", "))
            return parts.joinToString(" ").takeIf { it.isNotEmpty() }?.take(MAX_PROMPT_CHARS)
        }

        /** `{"text": "…"}` (json), or a plain-text body (response_format=text on some servers). */
        fun parseTranscript(body: String): String {
            val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull()
            if (root is JsonObject) {
                return (root["text"] as? JsonPrimitive)?.contentOrNull?.trim()
                    ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No text in the transcription")
            }
            if (body.isNotBlank() && !body.trimStart().startsWith("<")) return body.trim()
            throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty transcription response")
        }

        fun extensionFor(mimeType: String): String = when (mimeType.substringBefore(';').trim().lowercase()) {
            "audio/wav", "audio/x-wav", "audio/wave" -> "wav"
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/m4a", "audio/x-m4a", "audio/aac" -> "m4a"
            "audio/ogg", "audio/opus" -> "ogg"
            "audio/flac" -> "flac"
            "audio/webm" -> "webm"
            else -> "wav"
        }
    }
}

/** Runs [block], turning malformed-URL errors into a [ProviderException] like everything else. */
internal suspend fun <T> providerResult(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (e: ProviderException) {
    Result.failure(e)
} catch (e: IllegalArgumentException) {
    Result.failure(ProviderException(ProviderErrorKind.BAD_REQUEST, detail = "Invalid address"))
}
