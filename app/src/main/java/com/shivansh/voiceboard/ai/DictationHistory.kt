// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ai

import android.content.Context
import com.shivansh.voiceboard.security.SecretStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class HistoryEntry(val at: Long, val text: String, val raw: String? = null, val app: String? = null)

/**
 * The optional "keep the last 20 dictations" history. Off by default; stored as one encrypted blob in
 * [SecretStore] (same Keystore-backed key as the API keys, never backed up); wiped when switched off.
 */
class DictationHistory private constructor(context: Context) {
    private val secrets = SecretStore.get(context)
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Mutex()
    private val _entries = MutableStateFlow<List<HistoryEntry>>(emptyList())
    val entries: StateFlow<List<HistoryEntry>> = _entries.asStateFlow()

    suspend fun load(): List<HistoryEntry> = lock.withLock { read().also { _entries.value = it } }

    suspend fun add(entry: HistoryEntry) = lock.withLock {
        val list = (listOf(entry) + read()).take(MAX)
        secrets.putBlob(BLOB_ID, json.encodeToString(ListSerializer(HistoryEntry.serializer()), list))
        _entries.value = list
    }

    suspend fun clear() = lock.withLock {
        secrets.removeBlob(BLOB_ID)
        _entries.value = emptyList()
    }

    private suspend fun read(): List<HistoryEntry> =
        secrets.getBlob(BLOB_ID)?.let { runCatching { json.decodeFromString(ListSerializer(HistoryEntry.serializer()), it) }.getOrNull() }
            ?: emptyList()

    companion object {
        const val MAX = 20
        private const val BLOB_ID = "dictation_history"

        @Volatile private var instance: DictationHistory? = null
        fun get(context: Context) = instance ?: synchronized(this) {
            instance ?: DictationHistory(context.applicationContext).also { instance = it }
        }
    }
}
