// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.CleanupPrompt
import com.shivansh.voiceboard.ai.ModelOutput
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.SinglePassProvider
import com.shivansh.voiceboard.ai.SinglePassResult
import com.shivansh.voiceboard.ai.SttProvider
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okio.ByteString.Companion.toByteString
import java.util.concurrent.TimeUnit

/**
 * Gemini has no Whisper-style endpoint: the audio goes into a chat request as a base64 `input_audio`
 * part. The same request shape can also transcribe and clean up in one go ([transcribeAndClean]).
 */
class GeminiAudioProvider(
    override val id: String,
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val extras: JsonObject?,
    client: OkHttpClient,
) : SttProvider, SinglePassProvider {
    private val client = client.newBuilder()
        .callTimeout(OpenAiCompatibleSttProvider.STT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(OpenAiCompatibleSttProvider.STT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .writeTimeout(OpenAiCompatibleSttProvider.STT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    override val takesInstructions get() = true

    override suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        languageHint: String?,
        prompt: String?,
        vocabulary: List<String>,
    ): Result<String> = providerResult {
        val instruction = buildString {
            append(CleanupPrompt.transcribeInstruction(languageHint))
            prompt?.takeIf { it.isNotBlank() }?.let { append(' ').append(it) }
            vocabulary.filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let {
                append(" Spell these names and terms exactly: ").append(it.joinToString(", ")).append('.')
            }
        }
        val messages = buildJsonArray { add(audioMessage(instruction, audio, mimeType)) }
        val text = ModelOutput.clean(ChatCompletions.content(send(messages)))
        text.ifEmpty { throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty transcript") }
    }

    override suspend fun transcribeAndClean(
        audio: ByteArray,
        mimeType: String,
        system: String,
        languageHint: String?,
    ): Result<SinglePassResult> = providerResult {
        val instruction = CleanupPrompt.singlePassInstruction() +
            (languageHint?.let { "\nThe speaker most likely uses language code \"$it\"." } ?: "")
        val messages = buildJsonArray {
            add(ChatCompletions.systemMessage(system))
            add(audioMessage(instruction, audio, mimeType))
        }
        val result = CleanupPrompt.parseSinglePass(ChatCompletions.content(send(messages)))
        if (result.clean.isBlank()) throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "Empty answer")
        result
    }

    private suspend fun send(messages: JsonArray) =
        ChatCompletions.send(client, baseUrl, apiKey, model, messages, MAX_TOKENS, extras)

    companion object {
        /** About 3 minutes of speech, twice (single pass returns raw + clean). */
        const val MAX_TOKENS = 4096

        fun audioMessage(instruction: String, audio: ByteArray, mimeType: String) = buildJsonObject {
            put("role", "user")
            putJsonArray("content") {
                add(buildJsonObject { put("type", "text"); put("text", instruction) })
                add(buildJsonObject {
                    put("type", "input_audio")
                    putJsonObject("input_audio") {
                        put("data", audio.toByteString().base64())
                        put("format", OpenAiCompatibleSttProvider.extensionFor(mimeType).let { if (it == "mp3") "mp3" else "wav" })
                    }
                })
            }
        }
    }
}
