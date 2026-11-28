// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.LlmProvider
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderFactory
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.SinglePassProvider
import com.shivansh.voiceboard.ai.SttMode
import com.shivansh.voiceboard.ai.SttProvider
import okhttp3.OkHttpClient

/** Builds clients from presets: one generic OpenAI-compatible implementation, plus Gemini's audio-in-chat. */
class HttpProviderFactory(private val client: OkHttpClient) : ProviderFactory {

    override fun stt(preset: ProviderPreset, config: ProviderConfig, apiKey: String): SttProvider? {
        val stt = preset.stt ?: return null
        val model = config.sttModel(preset) ?: return null
        return when (stt.mode) {
            SttMode.OPENAI_TRANSCRIPTIONS ->
                OpenAiCompatibleSttProvider(preset.id, config.baseUrl(preset), apiKey, model, stt.vocabularyField, client)
            SttMode.CHAT_INPUT_AUDIO ->
                GeminiAudioProvider(preset.id, config.baseUrl(preset), apiKey, model, preset.llm?.requestExtras, client)
        }
    }

    override fun llm(preset: ProviderPreset, config: ProviderConfig, apiKey: String): LlmProvider? {
        val llm = preset.llm ?: return null
        return OpenAiCompatibleLlmProvider(preset.id, config.baseUrl(preset), apiKey, { model -> llm.extrasFor(model) }, client)
    }

    override fun singlePass(preset: ProviderPreset, config: ProviderConfig, apiKey: String): SinglePassProvider? {
        if (preset.stt?.singlePass != true) return null
        val model = config.sttModel(preset) ?: return null
        return GeminiAudioProvider(preset.id, config.baseUrl(preset), apiKey, model, preset.llm?.requestExtras, client)
    }
}
