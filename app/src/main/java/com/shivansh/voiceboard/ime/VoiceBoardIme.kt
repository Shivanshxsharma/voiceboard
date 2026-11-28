// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.annotation.SuppressLint
import android.content.Intent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RelativeLayout
import android.widget.Toast
import androidx.core.content.ContextCompat
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.MicMode
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.ai.VoiceRouting
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.settings.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * The bridge between HeliBoard's keyboard service and VoiceBoard's dictation. HeliBoard's code only
 * calls the @JvmStatic functions here (each call site is marked "VoiceBoard").
 */
object VoiceBoardIme {
    private const val STRIP_MIC_TAG = "voiceboard_strip_mic"
    private const val BAR_TAG = "voiceboard_dictation_bar"

    private var controller: DictationController? = null
    private var scope: CoroutineScope? = null
    private var watchJob: Job? = null
    private var strip: SuggestionStripView? = null
    private var bar: DictationBar? = null
    private var stripMic: ImageButton? = null

    /** A speech-to-text provider is set up and usable (kept up to date from settings). */
    @Volatile private var configured = false
    @Volatile private var prefs = DictationPrefs()
    private var imeRef: java.lang.ref.WeakReference<LatinIME>? = null

    /**
     * Not secret: whether dictation was set up last time we looked. Read synchronously when a field opens,
     * before the (async) settings have loaded, so the mic key shows right away after a restart.
     */
    private const val HINTS = "voiceboard_hints"
    private const val HINT_CONFIGURED = "dictation_configured"

    @JvmStatic fun onCreate(ime: LatinIME) {
        if (!BuildConfig.NETWORK_ENABLED) return // the offline flavor gets on-device voice in a later phase
        imeRef = java.lang.ref.WeakReference(ime)
        configured = runCatching { ime.getSharedPreferences(HINTS, android.content.Context.MODE_PRIVATE).getBoolean(HINT_CONFIGURED, false) }
            .getOrDefault(false)
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        controller = DictationController(ime).also { c -> c.listener = { ui -> render(ui) } }
        startWatching(ime)
    }

    @JvmStatic fun onDestroy() {
        controller?.destroy()
        controller = null
        scope?.cancel()
        scope = null
        watchJob = null
        imeRef = null
        strip = null; bar = null; stripMic = null
    }

    /** Settings live in credential-encrypted storage: start watching only once the phone has been unlocked. */
    private fun startWatching(ime: LatinIME) {
        if (watchJob?.isActive == true || SecretStore.get(ime).isLocked()) return
        val settings = VoiceBoardSettings.get(ime)
        val presets = ProviderPresets.all(ime)
        watchJob = scope?.launch {
            combine(settings.providerConfigs, settings.routing, settings.dictation, SecretStore.get(ime).masked) { configs, routing, dictation, keys ->
                val usable = presets.filter { p ->
                    val c = configs[p.id] ?: ProviderConfig()
                    p.supportsStt && c.enabled && c.sttModel(p) != null && p.id in keys
                }
                val primary = usable.firstOrNull { it.id == routing.sttProvider } ?: usable.firstOrNull().takeIf { routing.fallback }
                Triple(primary != null && routing.sttProvider != VoiceRouting.ON_DEVICE, primary?.name, dictation)
            }.catch { emit(Triple(false, null, DictationPrefs())) }.collect { (isConfigured, primaryName, dictation) ->
                if (configured != isConfigured)
                    runCatching { ime.getSharedPreferences(HINTS, android.content.Context.MODE_PRIVATE).edit().putBoolean(HINT_CONFIGURED, isConfigured).apply() }
                configured = isConfigured
                prefs = dictation
                controller?.prefs = dictation
                controller?.primaryProviderName = primaryName
                updateStripMic(ime.currentInputEditorInfo)
            }
        }
    }

    /**
     * For HeliBoard's InputAttributes: whether the voice key may show for this field.
     * VoiceBoard dictation counts as a voice input method, but never in password or incognito fields.
     */
    @JvmStatic fun canDictate(editorInfo: EditorInfo?): Boolean =
        controller != null && configured && FieldRules.allowsCloudVoice(editorInfo)

    /** For HeliBoard's voice key "enabled" state: another voice IME, or VoiceBoard dictation in this field. */
    @JvmStatic fun isVoiceKeyUsable(shortcutImeReady: Boolean): Boolean =
        shortcutImeReady || canDictate(imeRef?.get()?.currentInputEditorInfo)

    /** Called for the voice key (layout key or toolbar). Returns false to let HeliBoard switch to another voice IME. */
    @JvmStatic fun onVoiceKey(ime: LatinIME): Boolean {
        val c = controller ?: return false
        startWatching(ime)
        if (c.isBusy) {
            c.toggle()
            return true
        }
        if (!configured) {
            Toast.makeText(ime, R.string.vb_voice_not_set_up, Toast.LENGTH_LONG).show()
            runCatching {
                ime.startActivity(Intent(ime, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return true
        }
        c.toggle()
        return true
    }

    @JvmStatic fun onStartInputView(ime: LatinIME, editorInfo: EditorInfo?) {
        startWatching(ime)
        controller?.onStartInputView(editorInfo)
        updateStripMic(editorInfo)
    }

    @JvmStatic fun onFinishInputView() {
        controller?.onFinishInputView()
    }

    /** Adds the dictation bar and the strip mic to a (new) suggestion strip view. */
    @JvmStatic fun attachStrip(ime: LatinIME, view: SuggestionStripView?) {
        val c = controller ?: return
        strip = view
        if (view == null) { bar = null; stripMic = null; return }
        bar = (view.findViewWithTag<View>(BAR_TAG) as? DictationBar) ?: DictationBar(view.context, c).also {
            it.tag = BAR_TAG
            view.addView(it, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val wrapper = view.findViewById<LinearLayout>(R.id.suggestions_strip_wrapper)
        stripMic = (wrapper?.findViewWithTag<View>(STRIP_MIC_TAG) as? ImageButton) ?: wrapper?.let { w ->
            createStripMic(ime, c).also { w.addView(it, minOf(1, w.childCount)) }
        }
        render(c.state)
        updateStripMic(ime.currentInputEditorInfo)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createStripMic(ime: LatinIME, c: DictationController): ImageButton {
        val dp = ime.resources.displayMetrics.density
        return ImageButton(ime).apply {
            tag = STRIP_MIC_TAG
            setImageDrawable(ContextCompat.getDrawable(ime, R.drawable.vb_ic_mic)?.mutate()?.apply {
                setTint(Settings.getValues().mColors.get(ColorType.TOOL_BAR_KEY))
            })
            background = null
            contentDescription = ime.getString(R.string.vb_voice_title)
            layoutParams = LinearLayout.LayoutParams((40 * dp).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)
            setOnClickListener { if (prefs.micMode == MicMode.TAP) onVoiceKey(ime) }
            setOnTouchListener { _, event ->
                if (prefs.micMode != MicMode.HOLD || !configured) return@setOnTouchListener false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { c.start(); true }
                    MotionEvent.ACTION_UP -> { c.finish(); true }
                    MotionEvent.ACTION_CANCEL -> { c.cancel(); true }
                    else -> true
                }
            }
        }
    }

    private fun updateStripMic(editorInfo: EditorInfo?) {
        stripMic?.visibility = if (prefs.stripMic && canDictate(editorInfo)) View.VISIBLE else View.GONE
    }

    private fun render(ui: DictationUi) {
        val b = bar ?: return
        b.render(ui)
        // hide the suggestions underneath while the bar is up (the strip background may be transparent)
        strip?.findViewById<View>(R.id.suggestions_strip_wrapper)?.visibility =
            if (ui is DictationUi.Hidden) View.VISIBLE else View.INVISIBLE
    }
}
