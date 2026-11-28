// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/**
 * VoiceBoard's own (non-secret) settings: provider configs and routing.
 * Kept apart from HeliBoard's SharedPreferences, so HeliBoard's backup/restore never touches them,
 * and in credential-encrypted storage like the keys. API keys are in [com.shivansh.voiceboard.security.SecretStore].
 */
class VoiceBoardSettings private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { appContext.preferencesDataStoreFile(FILE) }
    )

    val providerConfigs: Flow<Map<String, ProviderConfig>> = dataStore.data.map { prefs ->
        prefs.asMap().mapNotNull { (key, value) ->
            if (!key.name.startsWith(PROVIDER_PREFIX)) return@mapNotNull null
            val config = runCatching { json.decodeFromString<ProviderConfig>(value as String) }.getOrNull()
                ?: return@mapNotNull null
            key.name.removePrefix(PROVIDER_PREFIX) to config
        }.toMap()
    }.flowOn(Dispatchers.IO)

    val routing: Flow<VoiceRouting> = dataStore.data.map { prefs ->
        prefs[ROUTING]?.let { runCatching { json.decodeFromString<VoiceRouting>(it) }.getOrNull() } ?: VoiceRouting()
    }

    val dictation: Flow<DictationPrefs> = dataStore.data.map { prefs ->
        prefs[DICTATION]?.let { runCatching { json.decodeFromString<DictationPrefs>(it) }.getOrNull() } ?: DictationPrefs()
    }

    suspend fun updateDictation(update: (DictationPrefs) -> DictationPrefs) {
        dataStore.edit { prefs ->
            val old = prefs[DICTATION]?.let { runCatching { json.decodeFromString<DictationPrefs>(it) }.getOrNull() } ?: DictationPrefs()
            prefs[DICTATION] = json.encodeToString(DictationPrefs.serializer(), update(old))
        }
    }

    /** GIPHY content rating: g, pg, pg-13 or r. */
    val gifRating: Flow<String> = dataStore.data.map { it[GIF_RATING] ?: DEFAULT_GIF_RATING }

    suspend fun setGifRating(rating: String) {
        dataStore.edit { it[GIF_RATING] = rating }
    }

    /** Last [MAX_TIMINGS] dictation timings, newest first. Numbers only, kept on this phone. */
    val timings: Flow<List<DictationTiming>> = dataStore.data.map { prefs ->
        prefs[TIMINGS]?.let { runCatching { json.decodeFromString<List<DictationTiming>>(it) }.getOrNull() } ?: emptyList()
    }

    suspend fun addTiming(timing: DictationTiming) {
        dataStore.edit { prefs ->
            val old = prefs[TIMINGS]?.let { runCatching { json.decodeFromString<List<DictationTiming>>(it) }.getOrNull() } ?: emptyList()
            prefs[TIMINGS] = json.encodeToString(ListSerializer(DictationTiming.serializer()), (listOf(timing) + old).take(MAX_TIMINGS))
        }
    }

    suspend fun clearTimings() {
        dataStore.edit { it.remove(TIMINGS) }
    }

    suspend fun providerConfig(id: String): ProviderConfig = providerConfigs.first()[id] ?: ProviderConfig()

    suspend fun updateProvider(id: String, update: (ProviderConfig) -> ProviderConfig) {
        dataStore.edit { prefs ->
            val key = stringPreferencesKey(PROVIDER_PREFIX + id)
            val old = prefs[key]?.let { runCatching { json.decodeFromString<ProviderConfig>(it) }.getOrNull() } ?: ProviderConfig()
            prefs[key] = json.encodeToString(ProviderConfig.serializer(), update(old))
        }
    }

    suspend fun updateRouting(update: (VoiceRouting) -> VoiceRouting) {
        dataStore.edit { prefs ->
            val old = prefs[ROUTING]?.let { runCatching { json.decodeFromString<VoiceRouting>(it) }.getOrNull() } ?: VoiceRouting()
            prefs[ROUTING] = json.encodeToString(VoiceRouting.serializer(), update(old))
        }
    }

    companion object {
        private const val FILE = "voiceboard_settings"
        private const val PROVIDER_PREFIX = "provider/"
        private val ROUTING = stringPreferencesKey("routing")
        private val DICTATION = stringPreferencesKey("dictation")
        private val TIMINGS = stringPreferencesKey("timings")
        private val GIF_RATING = stringPreferencesKey("gif_rating")
        const val DEFAULT_GIF_RATING = "pg-13"
        const val MAX_TIMINGS = 30

        @Volatile private var instance: VoiceBoardSettings? = null

        fun get(context: Context): VoiceBoardSettings = instance ?: synchronized(this) {
            instance ?: VoiceBoardSettings(context).also { instance = it }
        }
    }
}
