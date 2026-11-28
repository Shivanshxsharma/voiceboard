// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.security

import android.content.Context
import android.os.Build
import android.os.UserManager
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.google.crypto.tink.Aead
import com.google.crypto.tink.RegistryConfiguration
import com.google.crypto.tink.aead.AeadConfig
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Encrypted storage for API keys.
 *
 * - Each secret is encrypted with AES-256-GCM (Tink). The provider id is bound in as associated data,
 *   so a ciphertext copied to another provider's slot does not decrypt.
 * - The Tink keyset is itself encrypted by a non-exportable Android Keystore key.
 * - Ciphertexts live in a DataStore file in credential-encrypted storage (unavailable until the phone is
 *   unlocked once after boot) and the app has backups turned off.
 * - Plain-text keys are never logged and never stored. The UI only ever gets [mask]ed versions back,
 *   except for the network layer, which calls [get] right before a request.
 */
class SecretStore private constructor(context: Context) {
    private val appContext = context.applicationContext

    private val dataStore: DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { appContext.preferencesDataStoreFile(SECRETS_FILE) }
    )

    @Volatile private var aead: Aead? = null

    private fun aead(): Aead = aead ?: synchronized(this) {
        aead ?: run {
            AeadConfig.register()
            AndroidKeysetManager.Builder()
                .withSharedPref(appContext, KEYSET_NAME, KEYSET_PREF_FILE)
                .withKeyTemplate(KeyTemplates.get("AES256_GCM"))
                .withMasterKeyUri(MASTER_KEY_URI)
                .build()
                .keysetHandle
                .getPrimitive(RegistryConfiguration.get(), Aead::class.java)
        }.also { aead = it }
    }

    /** True until the user unlocks the phone for the first time after boot; keys can't be read then. */
    fun isLocked(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return false
        val um = appContext.getSystemService(Context.USER_SERVICE) as UserManager
        return !um.isUserUnlocked
    }

    suspend fun put(id: String, secret: String) = withContext(Dispatchers.IO) {
        val value = secret.trim()
        require(value.isNotEmpty())
        val cipher = aead().encrypt(value.toByteArray(Charsets.UTF_8), ad(id))
        dataStore.edit { it[pref(id)] = Base64.encodeToString(cipher, Base64.NO_WRAP) }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        dataStore.edit { it.remove(pref(id)) }
    }

    /** The plain-text secret, or null. Only for building a request; don't keep it around. */
    suspend fun get(id: String): String? = withContext(Dispatchers.IO) {
        val stored = dataStore.data.first()[pref(id)] ?: return@withContext null
        decrypt(id, stored)
    }

    /** Masked versions of all stored secrets, e.g. "gsk_…abcd", keyed by id. */
    val masked: Flow<Map<String, String>> = dataStore.data.map { prefs ->
        prefs.asMap().mapNotNull { (key, value) ->
            val id = key.name.removePrefix(PREFIX).takeIf { key.name.startsWith(PREFIX) } ?: return@mapNotNull null
            val plain = decrypt(id, value as String) ?: return@mapNotNull null
            id to mask(plain)
        }.toMap()
    }.flowOn(Dispatchers.IO) // decrypting touches the Keystore: keep it off the main thread

    private fun decrypt(id: String, stored: String): String? = try {
        String(aead().decrypt(Base64.decode(stored, Base64.NO_WRAP), ad(id)), Charsets.UTF_8)
    } catch (e: Exception) {
        // never log the value or the exception message (it could contain data); just the type
        android.util.Log.w(TAG, "could not decrypt secret for $id: ${e.javaClass.simpleName}")
        null
    }

    /** Encrypted storage for non-key data (dictation history). Never listed in [masked]. */
    suspend fun putBlob(id: String, value: String) = withContext(Dispatchers.IO) {
        val cipher = aead().encrypt(value.toByteArray(Charsets.UTF_8), (BLOB_PREFIX + id).toByteArray(Charsets.UTF_8))
        dataStore.edit { it[stringPreferencesKey(BLOB_PREFIX + id)] = Base64.encodeToString(cipher, Base64.NO_WRAP) }
    }

    suspend fun getBlob(id: String): String? = withContext(Dispatchers.IO) {
        val stored = dataStore.data.first()[stringPreferencesKey(BLOB_PREFIX + id)] ?: return@withContext null
        try {
            String(aead().decrypt(Base64.decode(stored, Base64.NO_WRAP), (BLOB_PREFIX + id).toByteArray(Charsets.UTF_8)), Charsets.UTF_8)
        } catch (e: Exception) {
            android.util.Log.w(TAG, "could not decrypt blob: ${e.javaClass.simpleName}")
            null
        }
    }

    suspend fun removeBlob(id: String) = withContext(Dispatchers.IO) {
        dataStore.edit { it.remove(stringPreferencesKey(BLOB_PREFIX + id)) }
    }

    /** Ids of all stored API keys (for export). */
    suspend fun ids(): List<String> = withContext(Dispatchers.IO) {
        dataStore.data.first().asMap().keys.map { it.name }.filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }
    }

    private fun pref(id: String) = stringPreferencesKey(PREFIX + id)
    private fun ad(id: String) = (PREFIX + id).toByteArray(Charsets.UTF_8)

    companion object {
        private const val TAG = "VoiceBoardSecrets"
        private const val SECRETS_FILE = "voiceboard_secrets"
        private const val KEYSET_NAME = "voiceboard_secrets_keyset"
        private const val KEYSET_PREF_FILE = "voiceboard_secrets_keyset_prefs"
        private const val MASTER_KEY_URI = "android-keystore://voiceboard_secrets_master_key"
        private const val PREFIX = "apikey:"
        private const val BLOB_PREFIX = "blob:"

        @Volatile private var instance: SecretStore? = null

        fun get(context: Context): SecretStore = instance ?: synchronized(this) {
            instance ?: SecretStore(context).also { instance = it }
        }

        /**
         * "sk-proj-abc…wxyz" style mask: a short recognisable prefix (up to the first '-' or '_', at most 5 characters before it)
         * and the last 4 characters. Short secrets show only the last 2.
         */
        fun mask(secret: String): String {
            val s = secret.trim()
            if (s.length <= 8) return "…" + s.takeLast(2)
            val sep = s.indexOfFirst { it == '-' || it == '_' }
            val prefix = if (sep in 1..5) s.substring(0, sep + 1) else ""
            return prefix + "…" + s.takeLast(4)
        }
    }
}
