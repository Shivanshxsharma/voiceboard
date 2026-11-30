// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.annotation.SuppressLint
import android.content.Context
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
import com.shivansh.voiceboard.gif.GifHooks
import com.shivansh.voiceboard.ondevice.ModelStore
import com.shivansh.voiceboard.ondevice.OnDeviceModels
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.database.ClipboardDao
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.suggestions.SuggestionStripView
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SettingsActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/**
 * The bridge between HeliBoard's keyboard service and VoiceBoard's dictation. HeliBoard's code only
 * calls the @JvmStatic functions here (each call site is marked "VoiceBoard").
 */
object VoiceBoardIme {
    private const val STRIP_MIC_TAG = "voiceboard_strip_mic"
    private const val GIF_KEY_TAG = "voiceboard_toolbar_gif"
    private const val THEME_KEY_TAG = "voiceboard_toolbar_theme"
    private const val BAR_TAG = "voiceboard_dictation_bar"

    /**
     * Not secret: whether dictation was usable last time we looked. Read synchronously when a field opens,
     * before the (async) settings have loaded, so the mic key shows right away after a restart.
     */
    private const val HINTS = "voiceboard_hints"
    private const val HINT_CONFIGURED = "dictation_configured"
    private const val HINT_PRIVATE = "private_voice_ready"

    private var controller: DictationController? = null
    private var scope: CoroutineScope? = null
    private var watchJob: Job? = null
    private var imeRef: WeakReference<LatinIME>? = null
    private var strip: SuggestionStripView? = null
    private var bar: DictationBar? = null
    private var stripMic: ImageButton? = null

    /** Dictation works in normal fields (cloud provider set up, or on-device model chosen). */
    @Volatile private var configured = false
    /** On-device voice is allowed and ready for password / incognito fields. */
    @Volatile private var privateReady = false
    @Volatile private var prefs = DictationPrefs()

    @JvmStatic fun onCreate(ime: LatinIME) {
        imeRef = WeakReference(ime)
        runCatching {
            val hints = ime.getSharedPreferences(HINTS, Context.MODE_PRIVATE)
            configured = hints.getBoolean(HINT_CONFIGURED, false)
            privateReady = hints.getBoolean(HINT_PRIVATE, false)
        }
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
        val models = ModelStore.get(ime)
        watchJob = scope?.launch {
            combine(settings.providerConfigs, settings.routing, settings.dictation, SecretStore.get(ime).masked, models.states) {
                    configs, routing, dictation, keys, modelStates ->
                val modelReady = OnDeviceModels.all.any { modelStates[it.id]?.installed == true }
                val onDevicePath = !BuildConfig.NETWORK_ENABLED || routing.sttProvider == VoiceRouting.ON_DEVICE
                val cloud = if (!BuildConfig.NETWORK_ENABLED) emptyList() else presets.filter { p ->
                    val c = configs[p.id] ?: ProviderConfig()
                    p.supportsStt && c.enabled && c.sttModel(p) != null && p.id in keys
                }
                val cloudPrimary = cloud.firstOrNull { it.id == routing.sttProvider } ?: cloud.firstOrNull().takeIf { routing.fallback }
                Snapshot(
                    configured = if (onDevicePath) modelReady else cloudPrimary != null,
                    privateReady = modelReady && dictation.onDevicePrivateFields,
                    onDevice = onDevicePath,
                    providerName = if (onDevicePath) ime.getString(R.string.vb_on_device_short) else cloudPrimary?.name,
                    prefs = dictation,
                )
            }.catch { emit(Snapshot(false, false, false, null, DictationPrefs())) }.collect { s ->
                if (configured != s.configured || privateReady != s.privateReady) runCatching {
                    ime.getSharedPreferences(HINTS, Context.MODE_PRIVATE).edit()
                        .putBoolean(HINT_CONFIGURED, s.configured).putBoolean(HINT_PRIVATE, s.privateReady).apply()
                }
                configured = s.configured
                privateReady = s.privateReady
                prefs = s.prefs
                controller?.let { c ->
                    c.prefs = s.prefs
                    c.primaryProviderName = s.providerName
                    c.onDeviceDefault = s.onDevice
                    c.privateVoiceReady = s.privateReady
                }
                updateStripMic(ime.currentInputEditorInfo)
            }
        }
    }

    private data class Snapshot(
        val configured: Boolean,
        val privateReady: Boolean,
        val onDevice: Boolean,
        val providerName: String?,
        val prefs: DictationPrefs,
    )

    /**
     * For HeliBoard's InputAttributes: whether the voice key may show for this field.
     * Password and incognito fields only get on-device voice, and only if the user allowed it.
     */
    @JvmStatic fun canDictate(editorInfo: EditorInfo?): Boolean {
        if (controller == null || editorInfo == null) return false
        return if (FieldRules.allowsCloudVoice(editorInfo)) configured else privateReady
    }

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
        if (!configured && !privateReady) {
            Toast.makeText(ime, if (BuildConfig.NETWORK_ENABLED) R.string.vb_voice_not_set_up else R.string.vb_voice_needs_model, Toast.LENGTH_LONG).show()
            runCatching {
                ime.requestHideSelf(0)
                ime.startActivity(Intent(ime, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    .putExtra(com.shivansh.voiceboard.settings.EXTRA_OPEN_SCREEN, com.shivansh.voiceboard.settings.VoiceBoardDestinations.VOICE))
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
        GifHooks.onStartInputView(editorInfo)
        // expire old clipboard entries now, not only when the history is opened (pinned ones stay)
        runCatching { ClipboardDao.getInstance(ime)?.clearOldClips() }
    }

    @JvmStatic fun onFinishInputView() {
        controller?.onFinishInputView()
        GifHooks.onFinishInputView()
    }

    /** Adds the dictation bar and the strip mic to a (new) suggestion strip view. */
    @JvmStatic fun attachStrip(ime: LatinIME, view: SuggestionStripView?) {
        GifHooks.attachStrip(ime, view)
        val c = controller ?: return
        strip = view
        if (view == null) { bar = null; stripMic = null; return }
        val wrapper = view.findViewById<LinearLayout>(R.id.suggestions_strip_wrapper)
        bar = ((view.findViewWithTag<View>(BAR_TAG) as? DictationBar) ?: DictationBar(view.context, c).also {
            it.tag = BAR_TAG
            view.addView(it, RelativeLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }).also { it.underneath = wrapper } // the bar fades the suggestions out under it
        // Gboard layout: [grid] [tools or suggestions] [mic]. The toolbar is match_parent in HeliBoard's layout,
        // which would leave no room for the mic, so it shares the free space by weight instead.
        view.findViewById<View>(R.id.toolbar_container)?.let { tc ->
            (tc.layoutParams as? LinearLayout.LayoutParams)?.let { tc.layoutParams = it.apply { width = 0; weight = 1f } }
        }
        stripMic = (wrapper?.findViewWithTag<View>(STRIP_MIC_TAG) as? ImageButton) ?: wrapper?.let { w ->
            createStripMic(ime, c).also { w.addView(it) } // last child = right end, like Gboard
        }
        view.findViewById<LinearLayout>(R.id.toolbar)?.let { addToolbarExtras(ime, it) }
        render(c.state)
        updateStripMic(ime.currentInputEditorInfo)
    }

    /** Gboard-style extras in the toolbar: GIF right after the emoji key, Theme right after Settings. */
    private fun addToolbarExtras(ime: LatinIME, toolbar: LinearLayout) {
        if (toolbar.findViewWithTag<View>(THEME_KEY_TAG) != null) return
        val template = (0 until toolbar.childCount).map { toolbar.getChildAt(it) }.firstOrNull { it is ImageButton }
        fun key(tag: String, icon: Int, label: Int, onClick: () -> Unit) =
            ImageButton(ime, null, R.attr.suggestionWordStyle).apply {
                this.tag = tag
                scaleType = android.widget.ImageView.ScaleType.CENTER
                setImageDrawable(ContextCompat.getDrawable(ime, icon)?.mutate()?.apply {
                    setTint(Settings.getValues().mColors.get(ColorType.TOOL_BAR_KEY))
                })
                contentDescription = ime.getString(label)
                layoutParams = (template?.layoutParams as? LinearLayout.LayoutParams)?.let { LinearLayout.LayoutParams(it) } // keeps the weight
                    ?: LinearLayout.LayoutParams((48 * ime.resources.displayMetrics.density).toInt(), ViewGroup.LayoutParams.MATCH_PARENT)
                setOnClickListener {
                    helium314.keyboard.latin.AudioAndHapticFeedbackManager.getInstance().performHapticAndAudioFeedback(
                        helium314.keyboard.keyboard.internal.keyboard_parser.floris.KeyCode.NOT_SPECIFIED, it,
                        helium314.keyboard.event.HapticEvent.KEY_PRESS)
                    onClick()
                }
            }
        fun indexAfter(key: helium314.keyboard.latin.utils.ToolbarKey, fallback: Int): Int {
            val i = (0 until toolbar.childCount).firstOrNull { toolbar.getChildAt(it).tag == key }
            return if (i == null) fallback else i + 1
        }
        if (GifHooks.available) {
            toolbar.addView(key(GIF_KEY_TAG, R.drawable.vb_ic_gif, R.string.vb_gif_tab) { GifHooks.openGifs() },
                indexAfter(helium314.keyboard.latin.utils.ToolbarKey.EMOJI, 0))
        }
        toolbar.addView(key(THEME_KEY_TAG, R.drawable.vb_ic_theme, R.string.vb_theme) { openThemes(ime) },
            indexAfter(helium314.keyboard.latin.utils.ToolbarKey.SETTINGS, minOf(2, toolbar.childCount)))
    }

    private fun openThemes(ime: LatinIME) {
        ime.requestHideSelf(0)
        runCatching {
            ime.startActivity(Intent(ime, SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(com.shivansh.voiceboard.settings.EXTRA_OPEN_SCREEN, com.shivansh.voiceboard.settings.VoiceBoardDestinations.THEME))
        }
    }

    /**
     * The mic at the right end of the strip. Gboard style: a round button filled with the key colour.
     * Apple style: just the icon, like the rest of Apple's bar. A press shrinks it a little and lets it spring back.
     */
    @SuppressLint("ClickableViewAccessibility")
    private fun createStripMic(ime: LatinIME, c: DictationController): ImageButton {
        val dp = ime.resources.displayMetrics.density
        val colors = Settings.getValues().mColors
        val iconColor = colors.get(ColorType.TOOL_BAR_KEY)
        val apple = com.shivansh.voiceboard.theme.KeyboardStyles.current(ime.prefs()) == com.shivansh.voiceboard.theme.KeyboardStyle.APPLE
        return ImageButton(ime).apply {
            tag = STRIP_MIC_TAG
            setImageDrawable(ContextCompat.getDrawable(ime, R.drawable.vb_ic_mic)?.mutate()?.apply { setTint(iconColor) })
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            val inset = (8 * dp).toInt()
            setPadding(inset, inset, inset, inset)
            val ripple = android.content.res.ColorStateList.valueOf(withAlpha(iconColor, 0.2f))
            background = if (apple) android.graphics.drawable.RippleDrawable(ripple, null, null)
                else android.graphics.drawable.RippleDrawable(ripple, android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.OVAL
                    setColor(colors.get(ColorType.KEY_BACKGROUND))
                }, null)
            contentDescription = ime.getString(R.string.vb_voice_title)
            layoutParams = LinearLayout.LayoutParams((36 * dp).toInt(), (36 * dp).toInt()).apply {
                gravity = android.view.Gravity.CENTER_VERTICAL
                marginStart = (4 * dp).toInt()
                marginEnd = (6 * dp).toInt()
            }
            setOnClickListener { if (prefs.micMode == MicMode.TAP) onVoiceKey(ime) }
            setOnTouchListener { v, event ->
                when (event.actionMasked) { // press feedback, whatever the mic mode
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).setInterpolator(VB_EASE).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(android.view.animation.OvershootInterpolator(2.2f)).start()
                }
                if (prefs.micMode != MicMode.HOLD || !canDictate(ime.currentInputEditorInfo)) return@setOnTouchListener false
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
        // Like Gboard, the mic is always there (before setup a tap opens Voice typing settings), except in
        // password / incognito fields when on-device voice isn't allowed there.
        val show = prefs.stripMic && controller != null && editorInfo != null &&
            (FieldRules.allowsCloudVoice(editorInfo) || canDictate(editorInfo))
        stripMic?.visibility = if (show) View.VISIBLE else View.GONE
    }

    /** The bar hides the suggestions underneath itself while it's up (the strip background may be transparent). */
    private fun render(ui: DictationUi) {
        bar?.render(ui)
    }
}
