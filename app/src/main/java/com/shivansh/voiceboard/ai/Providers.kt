// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

/** Speech-to-text. One instance per configured provider and model. */
interface SttProvider {
    val id: String

    /** True for chat models (Gemini) that take written instructions instead of a Whisper-style sample prompt. */
    val takesInstructions: Boolean get() = false

    /**
     * @param audio a complete audio file (WAV by default) in memory
     * @param languageHint ISO-639-1 code, or null to let the provider detect it
     * @param prompt free text that steers spelling and style (Whisper `prompt`); ignored where unsupported
     * @param vocabulary names and terms to spell correctly (sent as `prompt` or `context_bias`)
     */
    suspend fun transcribe(
        audio: ByteArray,
        mimeType: String,
        languageHint: String?,
        prompt: String?,
        vocabulary: List<String> = emptyList(),
    ): Result<String>
}

/** Chat-completions LLM used for cleanup. */
interface LlmProvider {
    val id: String
    suspend fun complete(system: String, user: String, model: String, maxTokens: Int = 1024): Result<String>
    /** `GET {baseUrl}/models` */
    suspend fun listModels(): Result<List<String>>
}

/** Raw transcript (if the model gave one back) plus the cleaned text. */
data class SinglePassResult(val raw: String?, val clean: String)

/** Providers that hear audio inside a chat request (Gemini) can transcribe and clean in one call. */
interface SinglePassProvider {
    val id: String
    suspend fun transcribeAndClean(audio: ByteArray, mimeType: String, system: String, languageHint: String?): Result<SinglePassResult>
}

/** Builds provider clients from presets and the user's config. Lives in the flavor with network access. */
interface ProviderFactory {
    fun stt(preset: ProviderPreset, config: ProviderConfig, apiKey: String): SttProvider?
    fun llm(preset: ProviderPreset, config: ProviderConfig, apiKey: String): LlmProvider?
    fun singlePass(preset: ProviderPreset, config: ProviderConfig, apiKey: String): SinglePassProvider?
}

/** An LLM client plus the model to use with it. */
data class LlmTarget(val provider: LlmProvider, val model: String) {
    val id get() = provider.id
}

/** Shared text post-processing for model output. */
object ModelOutput {
    private val think = Regex("<think>.*?</think>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val unclosedThink = Regex("^\\s*<think>.*", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val quotes = listOf("\"" to "\"", "“" to "”", "'" to "'", "«" to "»", "`" to "`")

    /** Drops reasoning blocks, code fences and wrapping quotes some models add despite instructions. */
    fun clean(text: String): String {
        var t = think.replace(text, "")
        if (unclosedThink.matches(t)) t = "" // the model ran out of tokens while thinking
        t = t.trim()
        if (t.startsWith("```") && t.endsWith("```") && t.length >= 6) {
            val inner = t.removePrefix("```").removeSuffix("```")
            // drop a language tag line such as ```text
            val firstLine = inner.substringBefore('\n')
            t = (if ('\n' in inner && firstLine.isNotEmpty() && firstLine.all { it.isLetter() }) inner.substringAfter('\n') else inner).trim()
        }
        for ((open, close) in quotes) {
            if (t.length >= 2 && t.startsWith(open) && t.endsWith(close) && t.count { it == open[0] } <= 2)
                t = t.substring(open.length, t.length - close.length).trim()
        }
        return t
    }
}
