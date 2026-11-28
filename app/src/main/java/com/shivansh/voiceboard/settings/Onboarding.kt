// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.core.net.toUri
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderNetwork
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.ai.VoiceRouting
import com.shivansh.voiceboard.ondevice.ModelStore
import com.shivansh.voiceboard.ondevice.OnDeviceModels
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Links
import helium314.keyboard.settings.SettingsDestination
import kotlinx.coroutines.launch

private const val PREFS = "voiceboard_onboarding"
private const val DONE = "done_v1"
private const val GESTURE_FAQ = "https://github.com/HeliBorg/HeliBoard/wiki/FAQ"

/** Dictionaries in HeliBoard's repository that matter for Hinglish / Hindi users (checked 2026-11-29). */
private val DICTIONARY_LINKS = listOf(
    "Hinglish" to "dictionaries/main_hi_zz.dict",
    "Hindi" to "dictionaries/main_hi.dict",
    "Hinglish emoji" to "emoji_cldr_signal_dictionaries/emoji_hi_zz.dict",
    "English emoji" to "emoji_cldr_signal_dictionaries/emoji_en.dict",
).map { (name, path) -> name to Links.DICTIONARY_URL + Links.DICTIONARY_DOWNLOAD_SUFFIX + path }

private fun Context.onboardingPrefs() = getSharedPreferences(PREFS, Context.MODE_PRIVATE)

/**
 * VoiceBoard's first-run steps, shown once after HeliBoard's own setup wizard (enable + select the keyboard).
 * Called from HeliBoard's SettingsActivity; returns true while it is showing.
 */
@Composable
fun voiceBoardOnboarding(): Boolean {
    val ctx = LocalContext.current
    var show by rememberSaveable { mutableStateOf(!ctx.onboardingPrefs().getBoolean(DONE, false)) }
    if (!show) return false
    fun finish(then: String? = null) {
        ctx.onboardingPrefs().edit { putBoolean(DONE, true) }
        show = false
        then?.let { SettingsDestination.navigateTo(it) }
    }
    var page by rememberSaveable { mutableIntStateOf(0) }
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 560.dp)) {
                if (page == 0) VoicePage(onNext = { page = 1 }, onFinish = ::finish)
                else ExtrasPage(onFinish = ::finish)
            }
        }
    }
    return true
}

@Composable
private fun ColumnScope.VoicePage(onNext: () -> Unit, onFinish: (String?) -> Unit) {
    Text(stringResource(R.string.vb_ob_voice_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
    Text(stringResource(R.string.vb_ob_voice_intro), style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
    if (BuildConfig.NETWORK_ENABLED) CloudCard()
    Spacer(Modifier.height(12.dp))
    PrivateCard(onFinish)
    Text(stringResource(R.string.vb_ob_privacy_line), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 16.dp))
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onNext) { Text(stringResource(R.string.vb_ob_skip)) }
        Spacer(Modifier.size(8.dp))
        Button(onClick = onNext) { Text(stringResource(R.string.vb_ob_next)) }
    }
}

/** Groq quick start: get a key, paste, save + test. */
@Composable
private fun CloudCard() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val groq = remember { ProviderPresets.get(ctx, "groq") } ?: return
    val secrets = remember { SecretStore.get(ctx) }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val masked by secrets.masked.collectAsState(initial = emptyMap())
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    OptionCard(stringResource(R.string.vb_ob_cloud_title), stringResource(R.string.vb_ob_cloud_text)) {
        if (masked["groq"] != null && result?.first != false) {
            ResultLine(true, stringResource(R.string.vb_ob_cloud_ready))
            return@OptionCard
        }
        OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, groq.keyUrl!!.toUri())) } }) {
            Text(stringResource(R.string.vb_ob_cloud_get_key))
        }
        OutlinedTextField(
            value = key,
            onValueChange = { key = it.trim() },
            label = { Text(stringResource(R.string.vb_api_key)) },
            placeholder = groq.keyHint?.let { { Text(it) } },
            singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            trailingIcon = {
                IconButton(onClick = {
                    ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
                        ?.getItemAt(0)?.coerceToText(ctx)?.let { key = it.toString().trim() }
                }) { Icon(painterResource(R.drawable.vb_ic_paste), stringResource(R.string.vb_key_paste)) }
            },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        )
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = key.isNotBlank() && !busy, onClick = {
                val k = key
                scope.launch {
                    busy = true
                    secrets.put("groq", k)
                    settings.updateProvider("groq") { it.copy(enabled = true) }
                    settings.updateRouting { r -> r.copy(sttProvider = r.sttProvider ?: "groq", cleanupProvider = r.cleanupProvider ?: "groq") }
                    val gateway = ProviderNetwork.gateway
                    result = if (gateway == null) null else gateway.testKey(groq, ProviderConfig().baseUrl(groq), k, null)
                        .fold({ true to ctx.getString(R.string.vb_test_ok) }, { false to errorText(ctx, it) })
                    if (result?.first == false) secrets.remove("groq")
                    key = ""
                    busy = false
                }
            }) { Text(stringResource(R.string.vb_key_save)) }
            if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
        result?.let { (ok, msg) -> if (!ok) ResultLine(false, msg, Modifier.padding(top = 8.dp)) }
    }
}

/** On-device: download Whisper Tiny here (standard), or go to the import screen (offline). */
@Composable
private fun PrivateCard(onFinish: (String?) -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ModelStore.get(ctx) }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val states by store.states.collectAsState()
    val tiny = OnDeviceModels.all.first()
    val state = states[tiny.id]
    var chosen by rememberSaveable { mutableStateOf(false) }
    // once the model is in, use it for voice typing (only if the user picked this option here)
    LaunchedEffect(state?.installed, chosen) {
        if (chosen && state?.installed == true && BuildConfig.NETWORK_ENABLED)
            settings.updateRouting { it.copy(sttProvider = VoiceRouting.ON_DEVICE, cleanupProvider = it.cleanupProvider ?: VoiceRouting.RULES, singlePass = false) }
    }
    val text = if (store.canDownload) stringResource(R.string.vb_ob_private_text, Formatter.formatShortFileSize(ctx, tiny.totalBytes))
        else stringResource(R.string.vb_ob_private_text_offline)
    OptionCard(stringResource(R.string.vb_ob_private_title), text) {
        when {
            state?.installed == true -> ResultLine(true, stringResource(R.string.vb_ob_private_ready))
            state?.progress != null -> LinearProgressIndicator(progress = { state.progress }, modifier = Modifier.fillMaxWidth())
            store.canDownload -> Button(onClick = { chosen = true; store.download(tiny) }) { Text(stringResource(R.string.vb_ob_private_download)) }
            else -> Button(onClick = { onFinish(VoiceBoardDestinations.ON_DEVICE) }) { Text(stringResource(R.string.vb_ob_private_setup)) }
        }
    }
}

@Composable
private fun ColumnScope.ExtrasPage(onFinish: (String?) -> Unit) {
    val ctx = LocalContext.current
    fun open(url: String) = runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    Text(stringResource(R.string.vb_ob_extras_title), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(bottom = 16.dp))
    OptionCard(stringResource(R.string.vb_ob_hinglish_title), stringResource(R.string.vb_ob_hinglish_text)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DICTIONARY_LINKS.forEach { (name, url) -> TextButton(onClick = { open(url) }) { Text(name) } }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onFinish(SettingsDestination.Languages) }) { Text(stringResource(R.string.vb_ob_languages)) }
            OutlinedButton(onClick = { onFinish(SettingsDestination.Dictionaries) }) { Text(stringResource(R.string.vb_ob_dictionaries)) }
        }
    }
    Spacer(Modifier.height(12.dp))
    OptionCard(stringResource(R.string.vb_ob_gesture_title), stringResource(R.string.vb_ob_gesture_text)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { open(GESTURE_FAQ) }) { Text(stringResource(R.string.vb_ob_gesture_how)) }
            OutlinedButton(onClick = { onFinish(SettingsDestination.Advanced) }) { Text(stringResource(R.string.vb_ob_gesture_load)) }
        }
    }
    if (BuildConfig.NETWORK_ENABLED) {
        Spacer(Modifier.height(12.dp))
        OptionCard(stringResource(R.string.vb_ob_gif_title), stringResource(R.string.vb_ob_gif_text)) {
            OutlinedButton(onClick = { onFinish(VoiceBoardDestinations.GIPHY) }) { Text(stringResource(R.string.vb_ob_gif_add)) }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 24.dp), horizontalArrangement = Arrangement.End) {
        Button(onClick = { onFinish(null) }) { Text(stringResource(R.string.vb_ob_done)) }
    }
}

@Composable
private fun OptionCard(title: String, text: String, content: @Composable ColumnScope.() -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            content()
        }
    }
}
