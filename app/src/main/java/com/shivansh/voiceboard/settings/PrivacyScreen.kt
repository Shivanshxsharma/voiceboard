// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.shivansh.voiceboard.ai.DictationHistory
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.PreferenceGroup
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private const val GIPHY_PRIVACY = "https://giphy.com/privacy"
private const val HUGGING_FACE_PRIVACY = "https://huggingface.co/privacy"

/** Plain-English summary of what stays on the phone and what goes where. */
@Composable
fun PrivacyScreen(onClickBack: () -> Unit, onOpenHistory: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val prefs by settings.dictation.collectAsState(initial = DictationPrefs())
    val scope = rememberCoroutineScope()
    fun open(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_privacy_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding).padding(bottom = 24.dp)) {
                PreferenceGroup(Modifier.padding(top = 8.dp)) {
                Section(R.string.vb_pv_typing_title, R.string.vb_pv_typing)
                Section(R.string.vb_pv_voice_title, R.string.vb_pv_voice)
                if (BuildConfig.NETWORK_ENABLED) Section(R.string.vb_pv_cleanup_title, R.string.vb_pv_cleanup)
                Section(R.string.vb_pv_private_fields_title, R.string.vb_pv_private_fields)
                if (BuildConfig.NETWORK_ENABLED) {
                    Section(R.string.vb_pv_keys_title, R.string.vb_pv_keys)
                    Section(R.string.vb_pv_gifs_title, R.string.vb_pv_gifs)
                }
                Section(R.string.vb_pv_network_title, R.string.vb_pv_network)
                Section(R.string.vb_pv_no_tracking_title, R.string.vb_pv_no_tracking)
                }

                PreferenceCategory(stringResource(R.string.vb_pv_history_title))
                PreferenceGroup {
                SwitchRow(stringResource(R.string.vb_pv_history_switch), stringResource(R.string.vb_pv_history_summary), prefs.keepHistory) { on ->
                    scope.launch {
                        settings.updateDictation { it.copy(keepHistory = on) }
                        if (!on) DictationHistory.get(ctx).clear() // switching off deletes what was kept
                    }
                }
                if (prefs.keepHistory)
                    Preference(name = stringResource(R.string.vb_history_title), onClick = onOpenHistory) { NextScreenIcon() }
                }

                PreferenceCategory(stringResource(R.string.vb_pv_providers_title))
                Text(stringResource(R.string.vb_pv_providers), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 32.dp, end = 24.dp, bottom = 8.dp))
                PreferenceGroup {
                if (BuildConfig.NETWORK_ENABLED) {
                    ProviderPresets.all(ctx).filter { it.privacyUrl != null }.forEach { preset ->
                        Preference(name = preset.name, description = preset.privacyNote, onClick = { open(preset.privacyUrl!!) })
                    }
                    Preference(name = "GIPHY", onClick = { open(GIPHY_PRIVACY) })
                }
                Preference(name = stringResource(R.string.vb_pv_hugging_face), onClick = { open(HUGGING_FACE_PRIVACY) })
                }
            }
        }
    }
}

@Composable
private fun Section(title: Int, text: Int) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary)
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 2.dp))
    }
}

/** The optional, encrypted list of recent dictations. */
@Composable
fun HistoryScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val history = remember { DictationHistory.get(ctx) }
    val entries by history.entries.collectAsState()
    val scope = rememberCoroutineScope()
    val format = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    LaunchedEffect(Unit) { history.load() }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_history_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                if (entries.isEmpty())
                    Text(stringResource(R.string.vb_history_empty), modifier = Modifier.padding(16.dp))
                entries.forEach { e ->
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(listOfNotNull(format.format(Date(e.at)), e.app).joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(e.text, style = MaterialTheme.typography.bodyLarge)
                        }
                        TextButton(onClick = {
                            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Vboard", e.text))
                            Toast.makeText(ctx, R.string.vb_history_copied, Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.vb_history_copy)) }
                    }
                }
                if (entries.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = { scope.launch { history.clear() } }, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.vb_history_clear))
                    }
                }
            }
        }
    }
}
