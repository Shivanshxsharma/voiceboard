// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ondevice

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.shivansh.voiceboard.net.FlavorNetwork
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** Downloads a URL to a file (standard flavor only; the offline flavor has no network access). */
interface ModelDownloader {
    /** Resumes from [partial] if it exists. Calls [onBytes] with the total bytes on disk so far. */
    suspend fun download(url: String, partial: File, onBytes: (Long) -> Unit)
}

data class ModelState(
    val installed: Boolean = false,
    /** 0..1 while downloading or importing. */
    val progress: Float? = null,
    val error: ModelError? = null,
)

enum class ModelError { NO_SPACE, NETWORK, CHECKSUM, IMPORT_MISSING, IMPORT_FAILED }

/**
 * Installs, verifies and deletes on-device models. Work runs in an app-wide scope so it survives
 * leaving the settings screen, but only ever starts when the user taps Download or Import.
 */
class ModelStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = mutableMapOf<String, Job>()
    private val _states = MutableStateFlow(OnDeviceModels.all.associate { it.id to ModelState(OnDeviceModels.isInstalled(appContext, it)) })
    val states: StateFlow<Map<String, ModelState>> = _states.asStateFlow()

    val canDownload get() = FlavorNetwork.downloader != null

    private fun set(id: String, f: (ModelState) -> ModelState) = _states.update { it + (id to f(it[id] ?: ModelState())) }

    fun refresh() = _states.update { m -> m.mapValues { (id, s) -> s.copy(installed = OnDeviceModels.get(id)?.let { OnDeviceModels.isInstalled(appContext, it) } == true) } }

    fun download(model: OnDeviceModel) {
        val downloader = FlavorNetwork.downloader ?: return
        if (jobs[model.id]?.isActive == true) return
        jobs[model.id] = scope.launch {
            val dir = OnDeviceModels.dir(appContext, model).apply { mkdirs() }
            val missing = model.files.filter { File(dir, it.name).length() != it.bytes }
            val needed = missing.sumOf { it.bytes - File(dir, it.name + PART).length().coerceAtMost(it.bytes) }
            if (!hasSpace(dir, needed)) return@launch set(model.id) { it.copy(progress = null, error = ModelError.NO_SPACE) }
            set(model.id) { ModelState(progress = 0f) }
            val done = model.files.filter { it !in missing }.sumOf { it.bytes }
            var finished = done
            try {
                for (file in missing) {
                    val part = File(dir, file.name + PART)
                    downloader.download(model.url(file), part) { bytes ->
                        set(model.id) { it.copy(progress = ((finished + bytes).toFloat() / model.totalBytes).coerceIn(0f, 1f)) }
                    }
                    if (part.length() != file.bytes || sha256(part.inputStream()) != file.sha256) {
                        part.delete()
                        return@launch set(model.id) { ModelState(error = ModelError.CHECKSUM) }
                    }
                    part.renameTo(File(dir, file.name))
                    finished += file.bytes
                }
                set(model.id) { ModelState(installed = OnDeviceModels.isInstalled(appContext, model)) }
            } catch (e: CancellationException) {
                set(model.id) { ModelState(installed = false) }
                throw e
            } catch (e: Exception) {
                set(model.id) { ModelState(error = ModelError.NETWORK) } // partial files stay, so a retry resumes
            }
        }
    }

    fun cancel(model: OnDeviceModel) {
        jobs.remove(model.id)?.cancel()
        set(model.id) { it.copy(progress = null) }
    }

    /**
     * Imports files the user downloaded in a browser (any names: browsers rename duplicates).
     * Each picked file is matched to the model's files by size and SHA-256.
     */
    fun import(model: OnDeviceModel, uris: List<Uri>) {
        if (jobs[model.id]?.isActive == true) return
        jobs[model.id] = scope.launch {
            val dir = OnDeviceModels.dir(appContext, model).apply { mkdirs() }
            set(model.id) { ModelState(progress = 0f) }
            try {
                uris.forEachIndexed { i, uri ->
                    val tmp = File(dir, "import-$i$PART")
                    appContext.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                    val match = model.files.firstOrNull { it.bytes == tmp.length() && it.sha256 == sha256(tmp.inputStream()) }
                    if (match != null) tmp.renameTo(File(dir, match.name)) else tmp.delete()
                    set(model.id) { it.copy(progress = (i + 1f) / uris.size) }
                }
                val installed = OnDeviceModels.isInstalled(appContext, model)
                set(model.id) { ModelState(installed = installed, error = if (installed) null else ModelError.IMPORT_MISSING) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                set(model.id) { ModelState(error = ModelError.IMPORT_FAILED) }
            }
        }
    }

    fun delete(model: OnDeviceModel) {
        cancel(model)
        OnDeviceModels.dir(appContext, model).deleteRecursively()
        if (OnDeviceStt.get(appContext).model?.id == model.id) OnDeviceStt.get(appContext).release()
        set(model.id) { ModelState(installed = false) }
    }

    private suspend fun hasSpace(dir: File, bytes: Long) = withContext(Dispatchers.IO) {
        runCatching { StatFs(dir.absolutePath).availableBytes > bytes + 50L * 1024 * 1024 }.getOrDefault(true)
    }

    companion object {
        private const val PART = ".part"

        @Volatile private var instance: ModelStore? = null
        fun get(context: Context) = instance ?: synchronized(this) { instance ?: ModelStore(context).also { instance = it } }

        fun sha256(input: InputStream): String = input.use {
            val md = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
            md.digest().joinToString("") { b -> "%02x".format(b) }
        }
    }
}
