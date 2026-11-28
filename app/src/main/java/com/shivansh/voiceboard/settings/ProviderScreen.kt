// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.shivansh.voiceboard.ai.ModelTier
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.ProviderNetwork
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.ProviderUrls
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.preferences.PreferenceCategory
import kotlinx.coroutines.launch

@Composable
fun ProviderScreen(providerId: String, onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val preset = remember(providerId) { ProviderPresets.get(ctx, providerId) }
    if (preset == null) {
        LaunchedEffect(Unit) { onClickBack() }
        return
    }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val secrets = remember { SecretStore.get(ctx) }
    val configs by settings.providerConfigs.collectAsState(initial = null)
    val masked by secrets.masked.collectAsState(initial = null)

    SearchSettingsScreen(onClickBack = onClickBack, title = preset.name, settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                val loadedConfigs = configs
                val loadedMasked = masked
                if (loadedConfigs != null && loadedMasked != null)
                    ProviderForm(preset, loadedConfigs[preset.id] ?: ProviderConfig(), loadedMasked[preset.id], settings, secrets)
            }
        }
    }
}

@Composable
private fun ColumnScope.ProviderForm(
    preset: ProviderPreset,
    config: ProviderConfig,
    maskedKey: String?,
    settings: VoiceBoardSettings,
    secrets: SecretStore,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pad = Modifier.padding(horizontal = 16.dp)

    // the key being typed lives only in memory (not rememberSaveable, so it never lands in saved state)
    var keyInput by remember { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var replacing by remember { mutableStateOf(false) }
    var baseUrl by remember { mutableStateOf(config.baseUrl(preset)) }
    var sttModel by remember { mutableStateOf(config.sttModel(preset).orEmpty()) }
    var llmModel by remember { mutableStateOf(config.llmModel(preset).orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) } // ok?, message

    preset.note?.let {
        Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = pad.padding(vertical = 12.dp))
    }

    Row(pad.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.vb_provider_enabled), style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = config.enabled, onCheckedChange = { on -> scope.launch { settings.updateProvider(preset.id) { it.copy(enabled = on) } } })
    }

    // --- API key
    PreferenceCategory(stringResource(R.string.vb_api_key))
    if (secrets.isLocked()) {
        Text(stringResource(R.string.vb_locked), modifier = pad)
    } else if (maskedKey != null && !replacing) {
        Row(pad.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.vb_api_key_saved), style = MaterialTheme.typography.bodyMedium)
                Text(maskedKey, style = MaterialTheme.typography.bodyLarge)
            }
            TextButton(onClick = { replacing = true; keyInput = ""; result = null }) { Text(stringResource(R.string.vb_key_replace)) }
            TextButton(onClick = {
                scope.launch {
                    secrets.remove(preset.id)
                    Toast.makeText(ctx, R.string.vb_key_removed, Toast.LENGTH_SHORT).show()
                }
                result = null
            }) { Text(stringResource(R.string.vb_key_remove)) }
        }
    } else {
        OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it.trim() },
            label = { Text(stringResource(R.string.vb_api_key)) },
            placeholder = preset.keyHint?.let { hint -> { Text(hint) } },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
            trailingIcon = {
                Row {
                    IconButton(onClick = { pasteText(ctx)?.let { keyInput = it.trim() } }) {
                        Icon(painterResource(R.drawable.vb_ic_paste), stringResource(R.string.vb_key_paste))
                    }
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            painterResource(if (showKey) R.drawable.vb_ic_visibility_off else R.drawable.vb_ic_visibility),
                            stringResource(if (showKey) R.string.vb_key_hide else R.string.vb_key_show)
                        )
                    }
                }
            },
            modifier = pad.fillMaxWidth()
        )
        Row(pad.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(enabled = keyInput.isNotBlank(), onClick = {
                val key = keyInput
                scope.launch {
                    secrets.put(preset.id, key)
                    // first key for this provider: switch it on and use it where nothing is chosen yet
                    settings.updateProvider(preset.id) { it.copy(enabled = true) }
                    settings.updateRouting { r ->
                        r.copy(
                            sttProvider = r.sttProvider ?: preset.id.takeIf { preset.supportsStt && config.sttModel(preset) != null },
                            cleanupProvider = r.cleanupProvider ?: preset.id.takeIf { preset.supportsLlm && config.llmModel(preset) != null },
                        )
                    }
                    Toast.makeText(ctx, R.string.vb_key_saved_toast, Toast.LENGTH_SHORT).show()
                }
                keyInput = ""
                showKey = false
                replacing = false
                result = null
            }) { Text(stringResource(R.string.vb_key_save)) }
            if (replacing)
                OutlinedButton(onClick = { replacing = false; keyInput = "" }) { Text(stringResource(R.string.vb_key_cancel)) }
        }
        Text(stringResource(R.string.vb_key_storage_note), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = pad.padding(top = 8.dp))
    }
    preset.keyUrl?.let { url -> LinkButton(stringResource(R.string.vb_get_key), url) }

    // --- Connection
    PreferenceCategory(stringResource(R.string.vb_connection))
    val baseUrlValid = ProviderUrls.isValidBaseUrl(baseUrl)
    OutlinedTextField(
        value = baseUrl,
        onValueChange = { text ->
            baseUrl = text.trim()
            if (ProviderUrls.isValidBaseUrl(baseUrl))
                scope.launch { settings.updateProvider(preset.id) { it.copy(baseUrl = baseUrl.takeIf { u -> u != preset.baseUrl }) } }
        },
        label = { Text(stringResource(R.string.vb_base_url)) },
        singleLine = true,
        isError = !baseUrlValid,
        supportingText = if (baseUrlValid) null else { { Text(stringResource(R.string.vb_base_url_invalid)) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
        modifier = pad.fillMaxWidth()
    )
    if (preset.baseUrlOptions.isNotEmpty()) {
        FlowRow(pad.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            preset.baseUrlOptions.forEach { option ->
                FilterChip(
                    selected = baseUrl.trimEnd('/') == option.url.trimEnd('/'),
                    onClick = {
                        baseUrl = option.url
                        scope.launch { settings.updateProvider(preset.id) { it.copy(baseUrl = option.url.takeIf { u -> u != preset.baseUrl }) } }
                    },
                    label = { Text(option.label) }
                )
            }
        }
        preset.baseUrlOptions.firstOrNull { it.url.trimEnd('/') == baseUrl.trimEnd('/') }?.note?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = pad)
        }
    }
    if (!preset.custom && baseUrl != preset.baseUrl) {
        TextButton(onClick = {
            baseUrl = preset.baseUrl
            scope.launch { settings.updateProvider(preset.id) { it.copy(baseUrl = null) } }
        }, modifier = pad) { Text(stringResource(R.string.vb_base_url_reset)) }
    }

    // --- Models
    PreferenceCategory(stringResource(R.string.vb_models))
    preset.stt?.let { stt ->
        ModelField(
            label = stringResource(R.string.vb_stt_model),
            value = sttModel,
            suggestions = (stt.suggestedModels + config.fetchedModels).distinct(),
            onChange = { m ->
                sttModel = m
                scope.launch { settings.updateProvider(preset.id) { it.copy(sttModel = m.takeIf { v -> v.isNotBlank() && v != stt.defaultModel }) } }
            },
        )
    }
    preset.llm?.let { llm ->
        val tierNames = mapOf(
            ModelTier.FAST to stringResource(R.string.vb_tier_fast),
            ModelTier.RECOMMENDED to stringResource(R.string.vb_tier_recommended),
            ModelTier.BEST to stringResource(R.string.vb_tier_best),
        )
        ModelField(
            label = stringResource(R.string.vb_llm_model),
            value = llmModel,
            suggestions = (llm.models.map { it.id } + llm.suggestedModels + config.fetchedModels).distinct(),
            tags = llm.models.associate { m -> m.id to listOfNotNull(tierNames[m.tier], m.note).joinToString(" · ") },
            onChange = { m ->
                llmModel = m
                scope.launch { settings.updateProvider(preset.id) { it.copy(llmModel = m.takeIf { v -> v.isNotBlank() && v != llm.defaultModel }) } }
            },
        )
    }

    // --- Test key / Fetch models (the only network calls on this screen, and only on tap)
    Row(pad.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                result = runCheck(ctx, preset, baseUrl, secrets) { gateway, key ->
                    gateway.testKey(preset, baseUrl, key, llmModel.ifBlank { null }).map { count ->
                        if (count == null) ctx.getString(R.string.vb_test_ok) else ctx.getString(R.string.vb_test_ok_models, count)
                    }
                }
                busy = false
            }
        }) { Text(stringResource(R.string.vb_test_key)) }
        OutlinedButton(enabled = !busy, onClick = {
            scope.launch {
                busy = true
                result = if (!preset.listsModels) false to errorText(ctx, ProviderException(ProviderErrorKind.NOT_SUPPORTED))
                else runCheck(ctx, preset, baseUrl, secrets) { gateway, key ->
                    gateway.listModels(baseUrl, key).map { models ->
                        settings.updateProvider(preset.id) { it.copy(fetchedModels = models) }
                        ctx.getString(R.string.vb_fetch_ok, models.size)
                    }
                }
                busy = false
            }
        }) { Text(stringResource(R.string.vb_fetch_models)) }
        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
    result?.let { (ok, message) -> ResultLine(ok, message, pad.padding(top = 8.dp)) }

    // --- Privacy
    PreferenceCategory(stringResource(R.string.vb_privacy))
    Text(stringResource(R.string.vb_privacy_what_is_sent), style = MaterialTheme.typography.bodyMedium, modifier = pad)
    Text(preset.privacyNote ?: stringResource(R.string.vb_generic_privacy_note), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = pad.padding(top = 8.dp))
    preset.privacyUrl?.let { url -> LinkButton(stringResource(R.string.vb_privacy_policy), url) }
    Spacer(Modifier.padding(bottom = 24.dp))
}

/** Shared checks before a network call; returns (ok, message) for the result line. */
private suspend fun runCheck(
    ctx: Context,
    preset: ProviderPreset,
    baseUrl: String,
    secrets: SecretStore,
    call: suspend (com.shivansh.voiceboard.ai.ProviderGateway, String) -> Result<String>,
): Pair<Boolean, String> {
    val gateway = ProviderNetwork.gateway ?: return false to ctx.getString(R.string.vb_no_network_build)
    if (!ProviderUrls.isValidBaseUrl(baseUrl)) return false to ctx.getString(R.string.vb_need_base_url)
    val key = secrets.get(preset.id) ?: return false to ctx.getString(R.string.vb_need_key)
    return call(gateway, key).fold({ true to it }, { false to errorText(ctx, it) })
}

internal fun errorText(ctx: Context, e: Throwable): String {
    if (e is com.shivansh.voiceboard.ai.NoProviderException) return ctx.getString(R.string.vb_err_no_provider)
    if (e is com.shivansh.voiceboard.ai.AllProvidersFailedException)
        return e.primaryError?.let { errorText(ctx, it) } ?: ctx.getString(R.string.vb_err_no_provider)
    val pe = e as? ProviderException ?: return ctx.getString(R.string.vb_err_bad_response)
    val base = ctx.getString(
        when (pe.kind) {
            ProviderErrorKind.INVALID_KEY -> R.string.vb_err_invalid_key
            ProviderErrorKind.RATE_LIMITED -> R.string.vb_err_rate_limited
            ProviderErrorKind.TIMEOUT -> R.string.vb_err_timeout
            ProviderErrorKind.NETWORK -> R.string.vb_err_network
            ProviderErrorKind.NOT_FOUND -> R.string.vb_err_not_found
            ProviderErrorKind.BAD_REQUEST -> R.string.vb_err_bad_request
            ProviderErrorKind.SERVER -> R.string.vb_err_server
            ProviderErrorKind.NOT_SUPPORTED -> R.string.vb_err_not_supported
            ProviderErrorKind.BAD_RESPONSE -> R.string.vb_err_bad_response
        }
    )
    val extra = listOfNotNull(pe.httpCode?.let { "HTTP $it" }, pe.detail).joinToString(": ")
    return if (extra.isEmpty() || pe.kind == ProviderErrorKind.NETWORK) base else "$base\n$extra"
}

/** A check or cross (Lucide) and a message, for Test key / Fetch models / Try cleanup results. */
@Composable
internal fun ResultLine(ok: Boolean, message: String, modifier: Modifier = Modifier) {
    val color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(if (ok) R.drawable.vb_ic_ok else R.drawable.vb_ic_error), null, tint = color, modifier = Modifier.size(20.dp))
        Text(message, color = if (ok) MaterialTheme.colorScheme.onSurface else color, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ModelField(label: String, value: String, suggestions: List<String>, tags: Map<String, String> = emptyMap(), onChange: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = { onChange(it.trim()) },
            label = { Text(label) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false),
            trailingIcon = if (suggestions.isEmpty()) null else {
                {
                    IconButton(onClick = { expanded = true }) {
                        Icon(painterResource(R.drawable.vb_ic_arrow_drop_down), stringResource(R.string.vb_pick_model))
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            suggestions.forEach { model ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(model)
                            tags[model]?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                        }
                    },
                    onClick = { expanded = false; onChange(model) }
                )
            }
        }
    }
}

@Composable
private fun LinkButton(text: String, url: String) {
    val ctx = LocalContext.current
    TextButton(
        onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } },
        modifier = Modifier.padding(horizontal = 8.dp)
    ) {
        Text(text)
        Spacer(Modifier.width(4.dp))
        Icon(painterResource(R.drawable.vb_ic_open_in_new), null, Modifier.size(16.dp))
    }
}

private fun pasteText(ctx: Context): String? {
    val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return null
    return cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(ctx)?.toString()
}
