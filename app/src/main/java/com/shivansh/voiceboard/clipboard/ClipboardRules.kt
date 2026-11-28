// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.clipboard

import android.content.ClipDescription
import android.os.Build
import android.view.inputmethod.EditorInfo
import com.shivansh.voiceboard.ime.FieldRules

/** What never goes into clipboard history (which stays on the phone; there is no sync). */
object ClipboardRules {
    /** Pre-Android 13 apps used this extra by name; it became ClipDescription.EXTRA_IS_SENSITIVE in 13. */
    private const val LEGACY_SENSITIVE_EXTRA = "android.content.extra.IS_SENSITIVE"

    /**
     * @param description of the new primary clip
     * @param editorInfo the field the keyboard is showing for, if it is showing (copies made there)
     * @param incognito the keyboard is in incognito mode (password field, app-requested or user setting)
     */
    @JvmStatic
    fun shouldSkip(description: ClipDescription?, editorInfo: EditorInfo?, incognito: Boolean): Boolean {
        if (isSensitive(description)) return true
        if (incognito) return true
        return editorInfo != null && FieldRules.isPassword(editorInfo.inputType)
    }

    fun isSensitive(description: ClipDescription?): Boolean {
        val extras = description?.extras ?: return false
        if (Build.VERSION.SDK_INT >= 33 && extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE)) return true
        return extras.getBoolean(LEGACY_SENSITIVE_EXTRA)
    }
}
