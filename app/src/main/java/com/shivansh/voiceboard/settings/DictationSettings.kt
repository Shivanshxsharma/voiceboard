// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.shivansh.voiceboard.ai.CleanupPrompt
import com.shivansh.voiceboard.ai.CleanupStyle
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.HindiScript
import com.shivansh.voiceboard.ai.MicMode
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.dialogs.ListPickerDialog
import helium314.keyboard.settings.dialogs.TextInputDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.PreferenceGroup
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Languages Whisper-style models understand (ISO-639-1), offered after Auto / English / Hindi / Hinglish. */
private val WHISPER_LANGUAGES = listOf(
    "af", "am", "ar", "as", "az", "ba", "be", "bg", "bn", "bo", "br", "bs", "ca", "cs", "cy", "da", "de", "el", "es",
    "et", "eu", "fa", "fi", "fo", "fr", "gl", "gu", "ha", "he", "hr", "ht", "hu", "hy", "id", "is", "it", "ja", "jv",
    "ka", "kk", "km", "kn", "ko", "la", "lb", "ln", "lo", "lt", "lv", "mg", "mi", "mk", "ml", "mn", "mr", "ms", "mt",
    "my", "ne", "nl", "nn", "no", "oc", "pa", "pl", "ps", "pt", "ro", "ru", "sa", "sd", "si", "sk", "sl", "sn", "so",
    "sq", "sr", "su", "sv", "sw", "ta", "te", "tg", "th", "tk", "tl", "tr", "tt", "uk", "ur", "uz", "vi", "yi", "yo", "zh",
)

@Composable
internal fun languageName(code: String): String = when (code) {
    DictationPrefs.AUTO -> stringResource(R.string.vb_lang_auto)
    DictationPrefs.HINGLISH -> stringResource(R.string.vb_lang_hinglish)
    else -> Locale.forLanguageTag(code).let { it.getDisplayName(it).replaceFirstChar { c -> c.titlecase(it) } }
}

@Composable
internal fun styleName(style: CleanupStyle) = stringResource(
    when (style) {
        CleanupStyle.CLEAN -> R.string.vb_style_clean
        CleanupStyle.VERBATIM -> R.string.vb_style_verbatim
        CleanupStyle.FORMAL -> R.string.vb_style_formal
        CleanupStyle.CASUAL -> R.string.vb_style_casual
        CleanupStyle.BULLETS -> R.string.vb_style_bullets
    }
)

/** Style, language, vocabulary and mic behaviour, on the Voice typing screen. */
@Composable
internal fun DictationSection(onOpenPerApp: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val prefs by settings.dictation.collectAsState(initial = DictationPrefs())
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) }
    fun update(f: (DictationPrefs) -> DictationPrefs) { scope.launch { settings.updateDictation(f) } }

    PreferenceCategory(stringResource(R.string.vb_dictation))
    PreferenceGroup {
    Preference(name = stringResource(R.string.vb_style), description = styleName(prefs.style), onClick = { dialog = "style" })
    Preference(
        name = stringResource(R.string.vb_per_app),
        description = if (prefs.perAppStyles.isEmpty()) stringResource(R.string.vb_per_app_summary_none)
            else stringResource(R.string.vb_per_app_summary, prefs.perAppStyles.size),
        onClick = onOpenPerApp,
    ) { NextScreenIcon() }
    Preference(name = stringResource(R.string.vb_language), description = languageName(prefs.language), onClick = { dialog = "language" })
    if (prefs.language == DictationPrefs.HINGLISH || prefs.language == "hi" || prefs.language == DictationPrefs.AUTO)
        Preference(
            name = stringResource(R.string.vb_script),
            description = stringResource(if (prefs.hindiScript == HindiScript.ROMAN) R.string.vb_script_roman else R.string.vb_script_devanagari),
            onClick = { dialog = "script" }
        )
    Preference(
        name = stringResource(R.string.vb_vocab),
        description = prefs.vocabulary.joinToString(", ").ifEmpty { stringResource(R.string.vb_vocab_empty) },
        onClick = { dialog = "vocab" }
    )
    Preference(
        name = stringResource(R.string.vb_mic_mode),
        description = stringResource(if (prefs.micMode == MicMode.TAP) R.string.vb_mic_tap else R.string.vb_mic_hold),
        onClick = { dialog = "mic" }
    )
    Preference(
        name = stringResource(R.string.vb_silence),
        description = if (prefs.silenceSeconds <= 0f) stringResource(R.string.vb_silence_off)
            else stringResource(R.string.vb_seconds, formatSeconds(prefs.silenceSeconds)),
        onClick = { dialog = "silence" }
    )
    Preference(
        name = stringResource(R.string.vb_max_len),
        description = stringResource(R.string.vb_minutes, prefs.maxSeconds / 60),
        onClick = { dialog = "max" }
    )
    SwitchRow(stringResource(R.string.vb_strip_mic), stringResource(R.string.vb_strip_mic_summary), prefs.stripMic) { on -> update { it.copy(stripMic = on) } }
    SwitchRow(stringResource(R.string.vb_edit_commands), stringResource(R.string.vb_edit_commands_summary), prefs.editCommands) { on ->
        update { it.copy(editCommands = on) }
    }
    }


    when (dialog) {
        "style" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = CleanupStyle.entries,
            selectedItem = prefs.style,
            onItemSelected = { s -> update { it.copy(style = s) } },
            title = { Text(stringResource(R.string.vb_style)) },
            getItemName = { styleName(it) },
        )
        "language" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = listOf(DictationPrefs.AUTO, "en", "hi", DictationPrefs.HINGLISH) +
                WHISPER_LANGUAGES.filter { it != "en" && it != "hi" }.sortedBy { Locale.forLanguageTag(it).getDisplayName(Locale.ENGLISH) },
            selectedItem = prefs.language,
            onItemSelected = { l -> update { it.copy(language = l) } },
            title = { Text(stringResource(R.string.vb_language)) },
            getItemName = { languageName(it) },
        )
        "script" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = HindiScript.entries,
            selectedItem = prefs.hindiScript,
            onItemSelected = { s -> update { it.copy(hindiScript = s) } },
            title = { Text(stringResource(R.string.vb_script)) },
            getItemName = { stringResource(if (it == HindiScript.ROMAN) R.string.vb_script_roman else R.string.vb_script_devanagari) },
        )
        "mic" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = MicMode.entries,
            selectedItem = prefs.micMode,
            onItemSelected = { m -> update { it.copy(micMode = m) } },
            title = { Text(stringResource(R.string.vb_mic_mode)) },
            getItemName = { stringResource(if (it == MicMode.TAP) R.string.vb_mic_tap else R.string.vb_mic_hold) },
        )
        "silence" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = listOf(0f, 1.5f, 2.5f, 4f, 6f),
            selectedItem = prefs.silenceSeconds,
            onItemSelected = { v -> update { it.copy(silenceSeconds = v) } },
            title = { Text(stringResource(R.string.vb_silence)) },
            getItemName = { if (it <= 0f) stringResource(R.string.vb_silence_off) else stringResource(R.string.vb_seconds, formatSeconds(it)) },
        )
        "max" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = listOf(60, 180, 300),
            selectedItem = prefs.maxSeconds,
            onItemSelected = { v -> update { it.copy(maxSeconds = v) } },
            title = { Text(stringResource(R.string.vb_max_len)) },
            getItemName = { stringResource(R.string.vb_minutes, it / 60) },
        )
        "vocab" -> TextInputDialog(
            onDismissRequest = { dialog = null },
            onConfirmed = { text ->
                val terms = text.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                update { it.copy(vocabulary = terms) }
            },
            title = { Text(stringResource(R.string.vb_vocab)) },
            description = { Text(stringResource(R.string.vb_vocab_hint)) },
            initialText = prefs.vocabulary.joinToString("\n"),
            singleLine = false,
            checkTextValid = { true },
        )
    }
}

/** Custom cleanup instructions and the timing log, at the bottom of the Voice typing screen. */
@Composable
internal fun AdvancedSection(onOpenTimings: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val prefs by settings.dictation.collectAsState(initial = DictationPrefs())
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf(false) }
    fun update(f: (DictationPrefs) -> DictationPrefs) { scope.launch { settings.updateDictation(f) } }

    PreferenceCategory(stringResource(R.string.vb_advanced))
    PreferenceGroup {
    if (helium314.keyboard.latin.BuildConfig.NETWORK_ENABLED) Preference( // the offline build has no AI cleanup
        name = stringResource(R.string.vb_custom_prompt),
        description = stringResource(if (prefs.customPrompt.isNullOrBlank()) R.string.vb_custom_prompt_default else R.string.vb_custom_prompt_custom),
        onClick = { editing = true }
    )
    Preference(name = stringResource(R.string.vb_timings), description = stringResource(R.string.vb_timings_summary), onClick = onOpenTimings) {
        NextScreenIcon()
    }
    BackupRow()
    }
    if (editing) TextInputDialog(
        onDismissRequest = { editing = false },
        onConfirmed = { text ->
            update { it.copy(customPrompt = text.trim().takeIf { t -> t.isNotEmpty() && t != CleanupPrompt.DEFAULT_TEMPLATE }) }
        },
        title = { Text(stringResource(R.string.vb_custom_prompt)) },
        description = { Text(stringResource(R.string.vb_custom_prompt_help)) },
        initialText = prefs.customPrompt ?: CleanupPrompt.DEFAULT_TEMPLATE,
        singleLine = false,
        neutralButtonText = stringResource(R.string.vb_custom_prompt_reset),
        onNeutral = { update { it.copy(customPrompt = null) } },
    )
}

private fun formatSeconds(v: Float) = if (v % 1f == 0f) v.toInt().toString() else v.toString()

/** On-device log of how long recent dictations took. Numbers and provider ids only. */
@Composable
fun TimingsScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val timings by settings.timings.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    fun name(id: String) = when (id) {
        com.shivansh.voiceboard.ai.VoiceRouting.ON_DEVICE -> ctx.getString(R.string.vb_on_device_short)
        com.shivansh.voiceboard.ai.VoiceRouting.RULES -> ctx.getString(R.string.vb_rules_cleanup)
        else -> ProviderPresets.get(ctx, id)?.name ?: id
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_timings), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                Text(stringResource(R.string.vb_timings_summary), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                if (timings.isEmpty()) Text(stringResource(R.string.vb_timings_empty), modifier = Modifier.padding(horizontal = 16.dp))
                timings.forEach { t ->
                    val providers = listOfNotNull(name(t.stt), t.cleanup?.let { name(it) }).distinct().joinToString(" + ") +
                        (if (t.singlePass) " (single pass)" else "") + (if (t.edit) " (edit)" else "") +
                        (if (t.fallbacks > 0) " (fallback)" else "")
                    Preference(
                        name = format.format(Date(t.at)),
                        description = stringResource(R.string.vb_timing_row, providers, t.audioMs / 1000f, t.uploadKb,
                            t.totalMs.toInt(), t.sttMs.toInt(), t.cleanupMs.toInt()),
                        onClick = { },
                    )
                }
                if (timings.isNotEmpty())
                    TextButton(onClick = { scope.launch { settings.clearTimings() } }, modifier = Modifier.padding(8.dp)) {
                        Text(stringResource(R.string.vb_timings_clear))
                    }
            }
        }
    }
}
