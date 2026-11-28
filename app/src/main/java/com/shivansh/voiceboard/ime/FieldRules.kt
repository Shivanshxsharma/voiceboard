// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo

/** Where cloud voice typing is allowed. Typed text never leaves the phone; voice only on user action. */
object FieldRules {
    fun isPassword(inputType: Int): Boolean {
        val cls = inputType and InputType.TYPE_MASK_CLASS
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (cls) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /** The app asked for incognito typing (e.g. a private browser tab). */
    fun isIncognito(imeOptions: Int): Boolean = imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0

    /** Cloud dictation is never offered in password fields or fields that ask for no personalised learning. */
    fun allowsCloudVoice(editorInfo: EditorInfo?): Boolean {
        if (editorInfo == null) return false
        return !isPassword(editorInfo.inputType) && !isIncognito(editorInfo.imeOptions)
    }
}
