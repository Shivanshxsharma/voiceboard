// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import com.shivansh.voiceboard.theme.KeyboardStyle
import com.shivansh.voiceboard.theme.KeyboardStyles
import com.shivansh.voiceboard.theme.VoiceBoardThemes
import helium314.keyboard.keyboard.KeyboardSwitcher
import helium314.keyboard.keyboard.KeyboardTheme
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory

/** Colours a preview needs: background, key, function key, text, accent (enter key), accent's icon colour. */
internal data class PreviewColors(val background: Color, val key: Color, val functional: Color, val text: Color, val accent: Color, val onAccent: Color)

private fun c(hex: String) = Color(hex.toColorInt())

/** Preview colours for HeliBoard's built-in themes (same values as KeyboardTheme), and VoiceBoard's. */
internal fun previewColors(context: Context, id: String): PreviewColors? {
    VoiceBoardThemes.palette(id)?.let { p ->
        return PreviewColors(c(p.background), c(p.key), c(p.functional), c(p.text), c(p.accent), c(p.onAccent))
    }
    fun pc(bg: String, key: String, fn: String, text: String, accent: String, onAccent: String = "#FFFFFF") =
        PreviewColors(c(bg), c(key), c(fn), c(text), c(accent), c(onAccent))
    return when (id) {
        KeyboardTheme.THEME_LIGHT -> pc("#E8EAED", "#FFFFFF", "#CCCED5", "#37474F", "#1A73E8")
        KeyboardTheme.THEME_DARK -> pc("#263238", "#364248", "#2D393F", "#FFFFFF", "#5E97F6")
        KeyboardTheme.THEME_DARKER -> pc("#0D0D0D", "#4D4D4D", "#1F1F1F", "#FFFFFF", "#5E97F6")
        KeyboardTheme.THEME_BLACK -> pc("#000000", "#1A1A1A", "#1A1A1A", "#FFFFFF", "#5E97F6")
        KeyboardTheme.THEME_HOLO_WHITE -> pc("#282828", "#444444", "#333333", "#FFFFFF", "#FFFFFF", "#282828")
        KeyboardTheme.THEME_BLUE_GRAY -> pc("#ECEFF1", "#FFFFFF", "#CFD8DC", "#000000", "#78909C")
        KeyboardTheme.THEME_BROWN -> pc("#EFEBE9", "#FFFFFF", "#D7CCC8", "#000000", "#8D6E63")
        KeyboardTheme.THEME_CHOCOLATE -> pc("#8C705E", "#C1A392", "#A87F67", "#FFFFFF", "#5080FF")
        KeyboardTheme.THEME_CLOUDY -> pc("#516171", "#75808E", "#636D79", "#FFFFFF", "#FF7181")
        KeyboardTheme.THEME_FOREST -> pc("#B57D58", "#E4D4BF", "#D4BA99", "#003200", "#4B6E4B")
        KeyboardTheme.THEME_INDIGO -> pc("#E8EAF6", "#FFFFFF", "#C5CAE9", "#000000", "#5C6BC0")
        KeyboardTheme.THEME_OCEAN -> pc("#596D9B", "#849DD4", "#5174C2", "#FFFFFF", "#FF7C00")
        KeyboardTheme.THEME_PINK -> pc("#FCE4EC", "#FFFFFF", "#F8BBD0", "#000000", "#EC407A")
        KeyboardTheme.THEME_SAND -> pc("#F2E8DA", "#FFFFFF", "#EAD3B9", "#000000", "#6E9BFF")
        KeyboardTheme.THEME_VIOLETTE -> pc("#7070AE", "#9696D8", "#7B7BCE", "#FFFFFF", "#FF60FF")
        KeyboardTheme.THEME_DYNAMIC -> if (Build.VERSION.SDK_INT >= 31) {
            val dark = dynamicDarkColorScheme(context)
            PreviewColors(dark.surfaceContainer, dark.surfaceContainerHighest, dark.secondaryContainer, dark.onSurface, dark.primary, dark.onPrimary)
        } else null
        else -> null // user-defined: no preview
    }
}

/**
 * A small drawing of the keyboard in [colors]: 3 letter rows and a bottom row. Gboard-like proportions, or
 * Apple's ([apple]: small corners, a shadow under each key, grey return key, "space").
 */
@Composable
internal fun KeyboardPreview(colors: PreviewColors, rounded: Boolean, borders: Boolean, big: Boolean, modifier: Modifier = Modifier, apple: Boolean = false) {
    val gap: Dp = if (big) 5.dp else 2.dp
    val radius: Dp = when {
        apple -> if (big) 6.dp else 2.dp
        rounded -> if (big) 9.dp else 3.5.dp
        else -> if (big) 4.dp else 1.5.dp
    }
    val shadow = if (apple) Color.Black.copy(alpha = 0.28f) else Color.Transparent
    val keyHeight: Dp = if (big) 40.dp else 12.dp
    val rows = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")

    @Composable
    fun RowScope.Key(label: String?, weight: Float, bg: Color, fg: Color = colors.text, shape: RoundedCornerShape = RoundedCornerShape(radius), small: Boolean = false) {
        Box(
            Modifier.weight(weight).height(keyHeight).clip(shape).background(shadow)
                .padding(bottom = if (apple) (if (big) 1.5.dp else 0.5.dp) else 0.dp).clip(shape)
                .background(if (borders || bg == colors.accent) bg else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            if (big && label != null) Text(label, color = fg, fontSize = if (small) 14.sp else 17.sp, textAlign = TextAlign.Center)
        }
    }

    Column(modifier.background(colors.background).padding(horizontal = gap * 1.5f, vertical = gap * 2), verticalArrangement = Arrangement.spacedBy(gap)) {
        rows.forEachIndexed { i, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                if (i == 1) Spacer(Modifier.weight(0.5f))
                if (i == 2) Key(if (big) "⇧" else null, 1.4f, colors.functional)
                row.forEach { ch -> Key(ch.toString(), 1f, colors.key) }
                if (i == 2) Key(if (big) "⌫" else null, 1.4f, colors.functional)
                if (i == 1) Spacer(Modifier.weight(0.5f))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            if (apple) {
                Key(if (big) "123" else null, 1.5f, colors.functional, small = true)
                Key(if (big) "☺" else null, 1.2f, colors.functional)
                Key(if (big) "space" else null, 5.3f, colors.key, small = true)
                Key(if (big) "return" else null, 2.5f, colors.accent, colors.onAccent, small = true)
            } else {
                Key(if (big) "?123" else null, 1.5f, colors.functional)
                Key(if (big) "," else null, 1f, colors.functional)
                Key(null, 5f, colors.key)
                Key(if (big) "." else null, 1f, colors.functional)
                // enter: Gboard draws it as the accent-coloured round key
                Key(if (big) "↵" else null, 1.5f, colors.accent, colors.onAccent,
                    if (rounded) RoundedCornerShape(50) else RoundedCornerShape(radius))
            }
        }
    }
}

/** Theme picker: big live preview, Gboard or Apple style, key options, and a grid of theme cards. */
@Composable
fun ThemePickerScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.prefs() }
    var version by remember { mutableIntStateOf(0) } // bumped after each change, so prefs are read again
    var editNight by remember { mutableStateOf(false) }
    val state = remember(version, editNight) { ThemeState.read(prefs, editNight) }
    val dayNight = state.dayNight
    val night = state.night
    val key = state.key
    val selected = state.selected
    val rounded = state.rounded
    val borders = state.borders
    val style = state.style
    val apple = style == KeyboardStyle.APPLE
    val available = KeyboardTheme.getAvailableDefaultColors(prefs, night)
    val brand = available.filter { id -> VoiceBoardThemes.brand.any { it.id == id } }
    val classic = available.filter { id -> VoiceBoardThemes.classic.any { it.id == id } }
    val others = available.filter { VoiceBoardThemes.palette(it) == null && previewColors(ctx, it) != null }

    fun apply(change: android.content.SharedPreferences.Editor.() -> Unit) {
        prefs.edit { change() }
        KeyboardSwitcher.getInstance().setThemeNeedsReload()
        version++
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_theme), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding).padding(bottom = 24.dp)) {
                val current = previewColors(ctx, selected)
                if (current != null)
                    KeyboardPreview(current, rounded, borders, big = true, apple = apple,
                        modifier = Modifier.padding(16.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)))
                StyleSection(style, night) { picked ->
                    KeyboardStyles.apply(prefs, picked)
                    version++
                }
                PreferenceCategory(stringResource(R.string.vb_theme))
                if (dayNight) {
                    SingleChoiceSegmentedButtonRow(Modifier.padding(horizontal = 16.dp).fillMaxWidth()) {
                        SegmentedButton(selected = !editNight, onClick = { editNight = false },
                            shape = SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.vb_theme_day)) }
                        SegmentedButton(selected = editNight, onClick = { editNight = true },
                            shape = SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.vb_theme_night)) }
                    }
                }
                FlowRow(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!apple) FilterChip(selected = rounded, label = { Text(stringResource(R.string.vb_theme_rounded)) }, leadingIcon = chipCheck(rounded), colors = chipColors(), onClick = {
                        apply { putString(Settings.PREF_THEME_STYLE, if (rounded) KeyboardTheme.STYLE_MATERIAL else KeyboardTheme.STYLE_ROUNDED) }
                    })
                    FilterChip(selected = borders, label = { Text(stringResource(R.string.key_borders)) }, leadingIcon = chipCheck(borders), colors = chipColors(), onClick = {
                        apply { putBoolean(Settings.PREF_THEME_KEY_BORDERS, !borders) }
                    })
                    FilterChip(selected = dayNight, label = { Text(stringResource(R.string.vb_theme_follow)) }, leadingIcon = chipCheck(dayNight), colors = chipColors(), onClick = {
                        apply { putBoolean(Settings.PREF_THEME_DAY_NIGHT, !dayNight) }
                        editNight = false
                    })
                    FilterChip(selected = state.numberRow, label = { Text(stringResource(R.string.number_row)) }, leadingIcon = chipCheck(state.numberRow), colors = chipColors(), onClick = {
                        apply { putBoolean(Settings.PREF_SHOW_NUMBER_ROW, !state.numberRow) }
                    })
                }
                ThemeGrid(stringResource(R.string.vb_theme_section_brand), brand, selected, rounded, borders, apple) { id -> apply { putString(key, id) } }
                ThemeGrid(stringResource(R.string.vb_theme_section_classic), classic, selected, rounded, borders, apple) { id -> apply { putString(key, id) } }
                ThemeGrid(stringResource(R.string.vb_theme_section_colors), others, selected, rounded, borders, apple) { id -> apply { putString(key, id) } }
                PreferenceCategory(stringResource(R.string.vb_theme_more))
                Preference(
                    name = stringResource(R.string.settings_screen_appearance),
                    description = stringResource(R.string.vb_theme_more_summary),
                    onClick = { SettingsDestination.navigateTo(SettingsDestination.Appearance) },
                )
            }
        }
    }
}

/** Two big cards, Gboard style and Apple style, each drawn in its own shape and colours. */
@Composable
private fun StyleSection(selected: KeyboardStyle, night: Boolean, onPick: (KeyboardStyle) -> Unit) {
    val ctx = LocalContext.current
    PreferenceCategory(stringResource(R.string.vb_style_title))
    Text(
        stringResource(R.string.vb_style_summary),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 32.dp, end = 24.dp, bottom = 10.dp),
    )
    val dark = night || (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        KeyboardStyle.entries.forEach { style ->
            val isSelected = style == selected
            val colors = previewColors(ctx, if (dark) style.night else style.day) ?: return@forEach
            val border by animateColorAsState(
                if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, label = "styleBorder")
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                    .border(if (isSelected) 2.dp else 1.dp, border, RoundedCornerShape(20.dp))
                    .clickable { onPick(style) }
            ) {
                Box {
                    KeyboardPreview(colors, rounded = true, borders = true, big = false, apple = style == KeyboardStyle.APPLE,
                        modifier = Modifier.fillMaxWidth())
                    if (isSelected)
                        Box(
                            Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(painterResource(R.drawable.vb_ic_check), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                        }
                }
                Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Text(stringResource(if (style == KeyboardStyle.APPLE) R.string.vb_style_apple else R.string.vb_style_gboard),
                        style = MaterialTheme.typography.titleSmall)
                    Text(stringResource(if (style == KeyboardStyle.APPLE) R.string.vb_style_apple_desc else R.string.vb_style_gboard_desc),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Selected chips get a check and a lime-tinted fill, so on/off is obvious on a black background. */
private fun chipCheck(selected: Boolean): (@Composable () -> Unit)? = if (!selected) null else {
    { Icon(painterResource(R.drawable.vb_ic_check), null, modifier = Modifier.size(18.dp)) }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
)

@Composable
private fun ThemeGrid(title: String, ids: List<String>, selected: String, rounded: Boolean, borders: Boolean, apple: Boolean, onPick: (String) -> Unit) {
    if (ids.isEmpty()) return
    val ctx = LocalContext.current
    PreferenceCategory(title)
    ids.chunked(3).forEach { row ->
        Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { id ->
                val colors = previewColors(ctx, id) ?: return@forEach
                val isSelected = id == selected
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                        .border(
                            if (isSelected) 2.dp else 1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                            RoundedCornerShape(18.dp)
                        )
                        .clickable { onPick(id) }
                ) {
                    Box {
                        KeyboardPreview(colors, rounded, borders, big = false, apple = apple, modifier = Modifier.fillMaxWidth())
                        if (isSelected)
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(6.dp).size(20.dp)
                                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(painterResource(R.drawable.vb_ic_check), null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(14.dp))
                            }
                    }
                    Text(
                        id.getStringResourceOrName("theme_name_", ctx),
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/** The theme preferences the picker shows, read once per change. */
private data class ThemeState(
    val dayNight: Boolean, val night: Boolean, val key: String, val selected: String, val rounded: Boolean, val borders: Boolean,
    val style: KeyboardStyle, val numberRow: Boolean,
) {
    companion object {
        fun read(prefs: android.content.SharedPreferences, editNight: Boolean): ThemeState {
            val dayNight = prefs.getBoolean(Settings.PREF_THEME_DAY_NIGHT, Defaults.PREF_THEME_DAY_NIGHT)
            val night = dayNight && editNight
            val key = if (night) Settings.PREF_THEME_COLORS_NIGHT else Settings.PREF_THEME_COLORS
            return ThemeState(
                dayNight, night, key,
                prefs.getString(key, if (night) Defaults.PREF_THEME_COLORS_NIGHT else Defaults.PREF_THEME_COLORS)!!,
                prefs.getString(Settings.PREF_THEME_STYLE, Defaults.PREF_THEME_STYLE) == KeyboardTheme.STYLE_ROUNDED,
                prefs.getBoolean(Settings.PREF_THEME_KEY_BORDERS, Defaults.PREF_THEME_KEY_BORDERS),
                KeyboardStyles.current(prefs),
                prefs.getBoolean(Settings.PREF_SHOW_NUMBER_ROW, Defaults.PREF_SHOW_NUMBER_ROW),
            )
        }
    }
}
