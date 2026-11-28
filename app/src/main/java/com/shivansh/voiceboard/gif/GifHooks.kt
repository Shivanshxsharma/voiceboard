// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.gif

import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import com.shivansh.voiceboard.net.FlavorNetwork
import helium314.keyboard.latin.LatinIME
import helium314.keyboard.latin.suggestions.SuggestionStripView

/** The GIF tab. Only the standard flavor has one (it needs the network); the offline flavor's is null. */
interface GifFeature {
    /** Adds the "GIF" tab to the emoji category strip of [palettes]. */
    fun addTab(tabStrip: LinearLayout, palettes: ViewGroup)
    /** An emoji category was picked or the emoji keyboard closed: show emojis again. */
    fun hidePanel(palettes: ViewGroup)
    fun attachStrip(ime: LatinIME, strip: SuggestionStripView?)
    /** While GIF search is active, typed keys go into the search query instead of the app. */
    fun captureKey(ime: LatinIME, codePoint: Int, keyCode: Int): Boolean
    fun captureText(ime: LatinIME, text: String): Boolean
    fun onStartInputView(editorInfo: EditorInfo?)
    fun onFinishInputView()
    /** The GIF button in the toolbar: opens the emoji keyboard on the GIF tab. */
    fun openGifs()
    /** For settings: checks a GIPHY key with one tiny request. */
    suspend fun testKey(key: String): Result<Unit>
}

/** Called from HeliBoard's emoji palette and LatinIME (each call site is marked "VoiceBoard"). */
object GifHooks {
    private val gifs get() = FlavorNetwork.gifs

    @JvmStatic fun addTab(tabStrip: LinearLayout, palettes: ViewGroup) { gifs?.addTab(tabStrip, palettes) }
    @JvmStatic fun hidePanel(palettes: ViewGroup) { gifs?.hidePanel(palettes) }
    @JvmStatic fun captureKey(ime: LatinIME, codePoint: Int, keyCode: Int): Boolean = gifs?.captureKey(ime, codePoint, keyCode) == true
    @JvmStatic fun captureText(ime: LatinIME, text: String?): Boolean = text != null && gifs?.captureText(ime, text) == true

    val available: Boolean get() = gifs != null
    fun openGifs() { gifs?.openGifs() }
    fun attachStrip(ime: LatinIME, strip: SuggestionStripView?) { gifs?.attachStrip(ime, strip) }
    fun onStartInputView(editorInfo: EditorInfo?) { gifs?.onStartInputView(editorInfo) }
    fun onFinishInputView() { gifs?.onFinishInputView() }
}
