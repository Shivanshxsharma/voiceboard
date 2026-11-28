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

    val all = listOf(GRAPHITE, GRAPHITE_LIGHT, INK, PAPER)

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
