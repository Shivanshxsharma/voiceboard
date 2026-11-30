// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.theme

import android.graphics.drawable.Drawable
import androidx.core.graphics.toColorInt
import helium314.keyboard.latin.common.Colors
import helium314.keyboard.latin.common.DefaultColors

/**
 * VoiceBoard's keyboard colour themes. Graphite (true black + lime) is the brand default;
 * Ink and Paper are the alternative directions. Plugged into HeliBoard's KeyboardTheme.
 */
object VoiceBoardThemes {
    data class Palette(
        val id: String,
        val dark: Boolean,
        val background: String,
        val key: String,
        val functional: String,
        val space: String,
        val text: String,
        val hint: String,
        val accent: String,
        /** Text/icons drawn on the accent (enter key, mic). */
        val onAccent: String,
        val gesture: String = accent,
    )

    val GRAPHITE = Palette("vb_graphite", true, "#000000", "#1C1C1E", "#2C2C2E", "#1C1C1E", "#F5F5F5", "#8E8E93", "#C6F432", "#0B0B0B")
    val GRAPHITE_LIGHT = Palette("vb_graphite_light", false, "#E9E9EE", "#FFFFFF", "#D4D4DB", "#FFFFFF", "#111111", "#6E6E73",
        "#C6F432", "#0B0B0B", gesture = "#5A7D00")
    val INK = Palette("vb_ink", true, "#17122B", "#2E2650", "#3A3163", "#2E2650", "#F4F1FF", "#A9A2C9", "#FF6B4A", "#17122B")
    val PAPER = Palette("vb_paper", false, "#F4F1EA", "#FFFFFF", "#E4DFD3", "#FFFFFF", "#1D1B26", "#77736A", "#4F46E5", "#FFFFFF")


    // Classic looks, used by the keyboard styles (KeyboardStyles). Gboard dark is sampled from Gboard on a phone.
    val GBOARD_DARK = Palette("vb_gboard_dark", true, "#000000", "#2E2E2E", "#141414", "#2E2E2E", "#E3E3E3", "#9A9A9A", "#80CBC4", "#0B0B0B")
    val GBOARD_LIGHT = Palette("vb_gboard_light", false, "#F1F3F4", "#FFFFFF", "#D3D8DD", "#FFFFFF", "#1F1F1F", "#5F6368", "#00796B", "#FFFFFF")
    // Apple's return key is a grey function key, so the accent is the function-key grey; the swipe trail stays blue
    val APPLE_LIGHT = Palette("vb_apple_light", false, "#D1D3D9", "#FFFFFF", "#ACB1BA", "#FFFFFF", "#000000", "#8A8A8E", "#ACB1BA", "#000000", gesture = "#007AFF")
    val APPLE_DARK = Palette("vb_apple_dark", true, "#1E1E20", "#5C5C5F", "#3A3A3D", "#5C5C5F", "#FFFFFF", "#A0A0A5", "#3A3A3D", "#FFFFFF", gesture = "#0A84FF")

    val brand = listOf(GRAPHITE, GRAPHITE_LIGHT, INK, PAPER)
    val classic = listOf(GBOARD_LIGHT, GBOARD_DARK, APPLE_LIGHT, APPLE_DARK)
    val all = brand + classic

    const val DEFAULT_DAY = "vb_graphite_light"
    const val DEFAULT_NIGHT = "vb_graphite"

    fun palette(id: String?) = all.firstOrNull { it.id == id }

    /** Theme ids for HeliBoard's colour list (light themes are hidden from the night list, like HeliBoard's own). */
    @JvmStatic
    fun ids(isNight: Boolean): Array<String> = all.filter { it.dark || !isNight }.map { it.id }.toTypedArray()

    /** HeliBoard colours for a VoiceBoard theme, or null if [themeName] isn't one. */
    @JvmStatic
    fun colors(themeName: String, themeStyle: String, hasBorders: Boolean, background: Drawable?): Colors? {
        val p = palette(themeName) ?: return null
        return DefaultColors(
            themeStyle,
            hasBorders,
            p.accent.toColorInt(),
            p.background.toColorInt(),
            p.key.toColorInt(),
            p.functional.toColorInt(),
            p.space.toColorInt(),
            p.text.toColorInt(),
            p.hint.toColorInt(),
            gesture = p.gesture.toColorInt(),
            keyboardBackground = background,
        )
    }
}
