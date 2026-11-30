// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.theme

import android.content.SharedPreferences
import android.content.res.Resources
import android.graphics.drawable.Drawable
import androidx.core.content.edit
import androidx.core.content.res.ResourcesCompat
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.ColorType
import helium314.keyboard.latin.settings.Settings

/**
 * Keyboard styles: a one-tap way to make Vboard look and feel like the keyboard people already know.
 * A style sets the key shape, a few layout choices and its own colours. Everything stays changeable
 * afterwards: any colour theme works with either style.
 */
enum class KeyboardStyle(val id: String, val day: String, val night: String) {
    /** Gboard: rounded keys, round function keys, a toolbar of tools above the keys. */
    GBOARD("gboard", VoiceBoardThemes.GBOARD_LIGHT.id, VoiceBoardThemes.GBOARD_DARK.id),
    /** Apple: smaller corner radius, a soft shadow under each key, "space" on the space bar, no key hints. */
    APPLE("apple", VoiceBoardThemes.APPLE_LIGHT.id, VoiceBoardThemes.APPLE_DARK.id),
}

object KeyboardStyles {
    const val PREF = "vb_keyboard_style"

    /** Read when the keyboard's colours load (KeyboardTheme), so key views pick the right drawables. */
    @Volatile private var active = KeyboardStyle.GBOARD

    fun current(prefs: SharedPreferences): KeyboardStyle =
        KeyboardStyle.entries.firstOrNull { it.id == prefs.getString(PREF, null) } ?: KeyboardStyle.GBOARD

    @JvmStatic fun load(prefs: SharedPreferences) {
        active = current(prefs)
    }

    /** Switches to [style]: key shape, layout details and the style's own day and night colours. */
    fun apply(prefs: SharedPreferences, style: KeyboardStyle) {
        val apple = style == KeyboardStyle.APPLE
        prefs.edit {
            putString(PREF, style.id)
            putString(Settings.PREF_THEME_STYLE, KeyboardTheme.STYLE_ROUNDED)
            putBoolean(Settings.PREF_THEME_KEY_BORDERS, true)
            putString(Settings.PREF_THEME_COLORS, style.day)
            putString(Settings.PREF_THEME_COLORS_NIGHT, style.night)
            putBoolean(Settings.PREF_SHOW_EMOJI_KEY, true) // both have an emoji key next to the space bar
            putBoolean(Settings.PREF_SHOW_HINTS, !apple) // Apple keys show no long-press hints
            putString(Settings.PREF_SPACE_BAR_TEXT, if (apple) "space" else "")
            // Gboard shows its tools whenever you're not typing; Apple keeps the bar for suggestions
            // (the tools are still one tap away behind the grid key)
            putBoolean(Settings.PREF_AUTO_SHOW_TOOLBAR, !apple)
        }
        active = style
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
    }

    /**
     * For HeliBoard's Colors.selectAndColorDrawable: Apple-style key backgrounds (small radius + bottom shadow),
     * or null to keep the theme's own drawable. Popups keep theirs.
     */
    @JvmStatic fun keyBackground(resources: Resources, color: ColorType, hasKeyBorders: Boolean): Drawable? {
        if (active != KeyboardStyle.APPLE || !hasKeyBorders) return null
        return when (color) {
            ColorType.KEY_BACKGROUND, ColorType.FUNCTIONAL_KEY_BACKGROUND, ColorType.SPACE_BAR_BACKGROUND, ColorType.ACTION_KEY_BACKGROUND ->
                ResourcesCompat.getDrawable(resources, R.drawable.vb_key_apple, null)?.mutate()
            else -> null
        }
    }
}
