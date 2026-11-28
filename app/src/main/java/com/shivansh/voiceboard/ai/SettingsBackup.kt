// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import com.shivansh.voiceboard.security.SecretStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The export file. API keys are only present if the user explicitly asked for them. */
@Serializable
data class SettingsExport(
    val format: String = FORMAT,
    val version: Int = 1,
    val providers: Map<String, ProviderConfig> = emptyMap(),
    val routing: VoiceRouting = VoiceRouting(),
    val dictation: DictationPrefs = DictationPrefs(),
    val gifRating: String = VoiceBoardSettings.DEFAULT_GIF_RATING,
    /** Plain-text API keys by provider id. Null unless "Include API keys" was ticked. */
    val keys: Map<String, String>? = null,
) {
    companion object {
        const val FORMAT = "voiceboard-settings"
    }
}

/**
 * Export / import of VoiceBoard's own settings (HeliBoard's settings have their own backup).
 * Not included: dictation history, timing log, downloaded models.
 */
object SettingsBackup {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }

    suspend fun export(settings: VoiceBoardSettings, secrets: SecretStore, includeKeys: Boolean): String {
        val keys = if (!includeKeys) null else secrets.ids().mapNotNull { id -> secrets.get(id)?.let { id to it } }.toMap()
        val data = SettingsExport(
            providers = settings.providerConfigs.first(),
            routing = settings.routing.first(),
            dictation = settings.dictation.first(),
            gifRating = settings.gifRating.first(),
            keys = keys,
        )
        return json.encodeToString(SettingsExport.serializer(), data)
    }

    /** Parses an export file; throws [IllegalArgumentException] if it isn't one. */
    fun parse(text: String): SettingsExport {
        val data = try {
            json.decodeFromString(SettingsExport.serializer(), text)
        } catch (e: Exception) {
            throw IllegalArgumentException("not a VoiceBoard settings file", e)
        }
        require(data.format == SettingsExport.FORMAT) { "not a VoiceBoard settings file" }
        return data
    }

    /** Applies [data]; returns how many API keys were imported. */
    suspend fun apply(data: SettingsExport, settings: VoiceBoardSettings, secrets: SecretStore): Int {
        data.providers.forEach { (id, config) -> settings.updateProvider(id) { config } }
        settings.updateRouting { data.routing }
        settings.updateDictation { data.dictation }
        settings.setGifRating(data.gifRating)
        var imported = 0
        data.keys?.forEach { (id, key) ->
            if (key.isNotBlank()) { secrets.put(id, key); imported++ }
        }
        return imported
    }
}
