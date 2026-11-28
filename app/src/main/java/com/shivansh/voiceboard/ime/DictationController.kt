// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import com.shivansh.voiceboard.ai.AllProvidersFailedException
import com.shivansh.voiceboard.ai.DictationHistory
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.HistoryEntry
import com.shivansh.voiceboard.ai.DictationResult
import com.shivansh.voiceboard.ai.DictationStage
import com.shivansh.voiceboard.ai.DictationTiming
import com.shivansh.voiceboard.ai.NoProviderException
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.SttHints
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.ai.VoiceEngine
import com.shivansh.voiceboard.audio.MicUnavailableException
import com.shivansh.voiceboard.audio.Recording
import com.shivansh.voiceboard.audio.VoiceRecorder
import com.shivansh.voiceboard.audio.Wav
import com.shivansh.voiceboard.ondevice.OnDeviceStt
import com.shivansh.voiceboard.settings.errorText
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** What the suggestion strip shows while VoiceBoard is dictating. */
sealed interface DictationUi {
    data object Hidden : DictationUi
    data class Recording(val elapsedMs: Long, val level: Float, val provider: String?, val editing: Boolean) : DictationUi
    data class Working(val stage: DictationStage) : DictationUi
    /** Text was inserted; Undo (and Raw, if cleanup changed something) are offered for a few seconds. */
    data class Done(val canRaw: Boolean) : DictationUi
    data class Message(val text: String) : DictationUi
}

/**
 * Runs one dictation at a time inside the keyboard: record → speech-to-text → cleanup → insert,
 * plus Undo / Raw afterwards. All UI calls happen on the main thread.
 */
class DictationController(private val ime: LatinIME) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val main = Handler(Looper.getMainLooper())
    private val engine = VoiceEngine(ime)
    private val settings = VoiceBoardSettings.get(ime)

    var listener: ((DictationUi) -> Unit)? = null
    var state: DictationUi = DictationUi.Hidden
        private set(value) {
            field = value
            listener?.invoke(value)
        }

    /** Latest settings, kept up to date by [VoiceBoardIme]. */
    @Volatile var prefs = DictationPrefs()
    @Volatile var primaryProviderName: String? = null
    /** Speech-to-text normally runs on the phone (offline build, or the user chose on-device). */
    @Volatile var onDeviceDefault = false
    /** On-device voice is allowed in password / incognito fields and a model is installed. */
    @Volatile var privateVoiceReady = false

    private var recorder: VoiceRecorder? = null
    private var work: Job? = null
    private var session: Session? = null
    private var undo: UndoInfo? = null
    private var lastLevelPost = 0L

    /** The field a dictation started in; text is only inserted back into the same field. */
    private data class Session(
        val packageName: String?,
        val fieldId: Int,
        val inputType: Int,
        val selected: String?,
        /** Password / incognito field: on-device only, nothing leaves the phone. */
        val privateField: Boolean,
        val stopAt: Long = 0,
    )

    private data class UndoInfo(val inserted: String, val raw: String?, val replacedSelection: String?)

    val isBusy get() = state is DictationUi.Recording || state is DictationUi.Working

    // ---------------------------------------------------------------- user actions

    /** The mic key / strip mic in tap mode: start, or finish a running recording. */
    fun toggle() = when (state) {
        is DictationUi.Recording -> finish()
        is DictationUi.Working -> Unit
        else -> start()
    }

    fun start() {
        if (isBusy) return
        val editorInfo = ime.currentInputEditorInfo
        val privateField = !FieldRules.allowsCloudVoice(editorInfo)
        if (privateField && !privateVoiceReady) {
            show(DictationUi.Message(ime.getString(R.string.vb_voice_blocked_field)))
            return
        }
        val rec = VoiceRecorder(
            context = ime,
            scope = scope,
            silenceLimitMs = (prefs.silenceSeconds * 1000).toInt(),
            maxMs = prefs.maxSeconds * 1000,
            onLevel = ::onLevel,
            onFinished = { result -> main.post { onRecorded(result) } },
        )
        if (!rec.hasPermission()) {
            MicPermissionActivity.start(ime)
            return
        }
        val connection = ime.inputLogic.mConnection
        // finish the word being typed, so HeliBoard's composing state and the field agree
        ime.inputLogic.finishInput()
        val selected = if (prefs.editCommands && !privateField && !onDeviceDefault && connection.hasSelection())
            connection.getSelectedText(0)?.toString()?.takeIf { it.isNotBlank() } else null
        session = Session(editorInfo?.packageName, editorInfo?.fieldId ?: 0, editorInfo?.inputType ?: 0, selected, privateField)
        undo = null
        recorder = rec
        val onDevice = privateField || onDeviceDefault
        state = DictationUi.Recording(0, 0f, if (onDevice) ime.getString(R.string.vb_on_device_short) else primaryProviderName, selected != null)
        rec.start()
        // load the on-device model while the user speaks, so it's ready when they stop
        if (onDevice) engine.onDeviceModel(prefs)?.let { model ->
            val stt = OnDeviceStt.get(ime).also { it.use(model) }
            scope.launch { runCatching { stt.preload(model, SttHints.onDeviceLanguage(prefs)) } }
        }
    }

    /** ✓: stop recording and process it. */
    fun finish() {
        if (state !is DictationUi.Recording) return
        session = session?.copy(stopAt = SystemClock.elapsedRealtime())
        recorder?.stop()
        state = DictationUi.Working(DictationStage.TRANSCRIBING)
    }

    /** ✕: throw away the recording or stop waiting for the provider. */
    fun cancel() {
        val rec = recorder
        recorder = null
        if (rec != null) scope.launch { rec.cancel() }
        work?.cancel()
        work = null
        session = null
        state = DictationUi.Hidden
    }

    fun undo() {
        val info = undo ?: return hide()
        val connection = ime.inputLogic.mConnection
        val before = connection.getTextBeforeCursor(info.inserted.length, 0)?.toString()
        if (before == info.inserted) {
            connection.beginBatchEdit()
            connection.deleteTextBeforeCursor(info.inserted.length)
            info.replacedSelection?.let { connection.commitText(it, 1) }
            connection.endBatchEdit()
        }
        undo = null
        hide()
    }

    /** Swaps the cleaned text for the raw transcript. */
    fun useRaw() {
        val info = undo ?: return hide()
        val raw = info.raw ?: return hide()
        val connection = ime.inputLogic.mConnection
        val before = connection.getTextBeforeCursor(info.inserted.length, 0)?.toString()
        if (before == info.inserted) {
            connection.beginBatchEdit()
            connection.deleteTextBeforeCursor(info.inserted.length)
            val context = connection.getTextBeforeCursor(CONTEXT_CHARS, 0)
            val text = TextInsertion.prepare(raw, context, prefs.vocabulary)
            connection.commitText(text, 1)
            connection.endBatchEdit()
            undo = info.copy(inserted = text, raw = null)
            show(DictationUi.Done(canRaw = false))
        } else hide()
    }

    // ---------------------------------------------------------------- keyboard lifecycle

    fun onStartInputView(editorInfo: EditorInfo?) {
        if (state is DictationUi.Done || state is DictationUi.Message) hide()
        if (isBusy && session?.let { it.packageName != editorInfo?.packageName || it.fieldId != editorInfo?.fieldId } == true)
            cancel()
    }

    /** Keyboard hidden: never keep listening, and never insert into a field the user has left. */
    fun onFinishInputView() {
        if (isBusy) {
            val wasWorking = state is DictationUi.Working
            cancel()
            if (wasWorking) Toast.makeText(ime, R.string.vb_discarded, Toast.LENGTH_SHORT).show()
        } else hide()
    }

    fun destroy() {
        cancel()
        OnDeviceStt.get(ime).release()
        scope.cancel()
        main.removeCallbacksAndMessages(null)
    }

    // ---------------------------------------------------------------- internals

    private fun onLevel(level: Float, elapsedMs: Long) {
        val now = SystemClock.uptimeMillis()
        if (now - lastLevelPost < 40) return // ~25 updates per second is plenty
        lastLevelPost = now
        main.post {
            val s = state
            if (s is DictationUi.Recording) state = s.copy(elapsedMs = elapsedMs, level = level)
        }
    }

    private fun onRecorded(result: Result<Recording>) {
        recorder = null
        val recording = result.getOrElse { e ->
            session = null
            val text = when (e) {
                is MicUnavailableException -> ime.getString(R.string.vb_mic_busy)
                is SecurityException -> { MicPermissionActivity.start(ime); return hide() }
                else -> ime.getString(R.string.vb_mic_busy)
            }
            return show(DictationUi.Message(text))
        }
        // auto-stop (silence / max length) arrives here without finish() having been called
        if (session?.stopAt == 0L) session = session?.copy(stopAt = SystemClock.elapsedRealtime())
        if (!recording.heardSpeech) {
            recording.wipe()
            session = null
            return show(DictationUi.Message(ime.getString(R.string.vb_no_speech)))
        }
        state = DictationUi.Working(DictationStage.TRANSCRIBING)
        process(recording)
    }

    private fun process(recording: Recording) {
        val s = session ?: return recording.wipe()
        val p = prefs.copy(style = prefs.styleFor(s.packageName)) // per-app style
        val appName = appLabel(s.packageName)
        work = scope.launch {
            val onStage = { stage: DictationStage -> main.post { if (state is DictationUi.Working) state = DictationUi.Working(stage) }; Unit }
            val result = try {
                if (s.selected != null) engine.edit(recording.wav, Wav.MIME, s.selected, p, onStage)
                else engine.dictate(recording.wav, Wav.MIME, p, appName, s.privateField, onStage)
            } catch (e: CancellationException) {
                throw e
            } finally {
                recording.wipe() // audio never outlives the request, success or not
            }
            work = null
            result.onSuccess { insert(s, it, recording, appName) }.onFailure { fail(it) }
        }
    }

    private fun insert(s: Session, result: DictationResult, recording: Recording, appName: String?) {
        val editorInfo = ime.currentInputEditorInfo
        if (!ime.isInputViewShown || editorInfo?.packageName != s.packageName || editorInfo.fieldId != s.fieldId) {
            Toast.makeText(ime, R.string.vb_discarded, Toast.LENGTH_SHORT).show()
            session = null
            return hide()
        }
        val connection = ime.inputLogic.mConnection
        connection.beginBatchEdit()
        val replaced = if (connection.hasSelection()) connection.getSelectedText(0)?.toString() else null
        val context = connection.getTextBeforeCursor(CONTEXT_CHARS, 0)
        val text = if (s.selected != null) result.text.trim() else TextInsertion.prepare(result.text, context, prefs.vocabulary)
        connection.commitText(text, 1)
        connection.endBatchEdit()
        val totalMs = SystemClock.elapsedRealtime() - s.stopAt
        session = null

        val canRaw = s.selected == null && result.raw.trim() != result.text.trim()
        undo = UndoInfo(text, if (canRaw) result.raw else null, replaced)
        show(DictationUi.Done(canRaw))

        if (result.fallbacks.isNotEmpty()) {
            val failed = result.fallbacks.first()
            val used = listOfNotNull(result.sttProviderId, result.cleanupProviderId).distinct().joinToString(" + ") { providerName(it) }
            Toast.makeText(
                ime,
                ime.getString(R.string.vb_used_fallback, providerName(failed.providerId), errorText(ime, failed.error).lines().first(), used),
                Toast.LENGTH_LONG
            ).show()
        }
        // optional history (off by default); never for password / incognito fields or voice edits
        if (prefs.keepHistory && !s.privateField && s.selected == null) scope.launch {
            runCatching {
                DictationHistory.get(ime).add(HistoryEntry(System.currentTimeMillis(), text.trim(), result.raw.takeIf { canRaw }, appName))
            }
        }
        scope.launch {
            runCatching {
                settings.addTiming(
                    DictationTiming(
                        at = System.currentTimeMillis(), audioMs = recording.durationMs, uploadKb = recording.wav.size / 1024,
                        sttMs = result.sttMs, cleanupMs = result.cleanupMs, totalMs = totalMs,
                        stt = result.sttProviderId, cleanup = result.cleanupProviderId, singlePass = result.singlePass,
                        fallbacks = result.fallbacks.size, edit = s.selected != null,
                    )
                )
            }
        }
    }

    private fun fail(e: Throwable) {
        session = null
        val text = when (e) {
            is NoProviderException -> ime.getString(R.string.vb_voice_not_set_up)
            is AllProvidersFailedException -> errorText(ime, e).lines().first()
            else -> errorText(ime, e).lines().first()
        }
        show(DictationUi.Message(text))
    }

    private fun providerName(id: String?) = when (id) {
        com.shivansh.voiceboard.ai.VoiceRouting.ON_DEVICE -> ime.getString(R.string.vb_on_device_short)
        com.shivansh.voiceboard.ai.VoiceRouting.RULES -> ime.getString(R.string.vb_rules_cleanup)
        else -> id?.let { ProviderPresets.get(ime, it)?.name } ?: id.orEmpty()
    }

    private fun appLabel(packageName: String?): String? {
        packageName ?: return null
        return try {
            val pm = ime.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            packageName
        }
    }

    private val hideRunnable = Runnable { if (state is DictationUi.Done || state is DictationUi.Message) state = DictationUi.Hidden }

    private fun show(newState: DictationUi) {
        main.removeCallbacks(hideRunnable)
        state = newState
        when (newState) {
            is DictationUi.Done -> main.postDelayed(hideRunnable, CHIPS_MS)
            is DictationUi.Message -> main.postDelayed(hideRunnable, MESSAGE_MS)
            else -> Unit
        }
    }

    private fun hide() {
        main.removeCallbacks(hideRunnable)
        if (!isBusy) state = DictationUi.Hidden
    }

    companion object {
        const val CHIPS_MS = 5_000L
        const val MESSAGE_MS = 3_500L
        const val CONTEXT_CHARS = 64
    }
}
