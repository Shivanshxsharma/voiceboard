// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.Intent
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.ai.VoiceRouting
import com.shivansh.voiceboard.ondevice.ModelError
import com.shivansh.voiceboard.ondevice.ModelStore
import com.shivansh.voiceboard.ondevice.OnDeviceModel
import com.shivansh.voiceboard.ondevice.OnDeviceModels
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.preferences.PreferenceCategory
import kotlinx.coroutines.launch

@Composable
internal fun modelDescription(model: OnDeviceModel) = stringResource(
    when (model.size) {
        "tiny" -> R.string.vb_model_tiny
        "base" -> R.string.vb_model_base
        else -> R.string.vb_model_small
    }
)

internal fun modelName(model: OnDeviceModel) = "Whisper " + model.size.replaceFirstChar { it.uppercase() }

/** Download / import / delete on-device speech models and choose how on-device voice is used. */
@Composable
fun OnDeviceScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { ModelStore.get(ctx).also { it.refresh() } }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val states by store.states.collectAsState()
    val prefs by settings.dictation.collectAsState(initial = DictationPrefs())
    val routing by settings.routing.collectAsState(initial = VoiceRouting())
    val scope = rememberCoroutineScope()
    var importing by remember { mutableStateOf<OnDeviceModel?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        importing?.let { model -> if (uris.isNotEmpty()) store.import(model, uris) }
        importing = null
    }
    val installed = OnDeviceModels.all.filter { states[it.id]?.installed == true }
    val inUse = OnDeviceModels.get(prefs.onDeviceModel)?.takeIf { it in installed } ?: installed.firstOrNull()

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_on_device_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                Text(stringResource(R.string.vb_on_device_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))

                if (installed.isNotEmpty()) {
                    if (BuildConfig.NETWORK_ENABLED)
                        SwitchRow(
                            stringResource(R.string.vb_on_device_use_all), stringResource(R.string.vb_on_device_use_all_summary),
                            routing.sttProvider == VoiceRouting.ON_DEVICE
                        ) { on ->
                            scope.launch {
                                settings.updateRouting {
                                    if (on) it.copy(sttProvider = VoiceRouting.ON_DEVICE, cleanupProvider = it.cleanupProvider ?: VoiceRouting.RULES, singlePass = false)
                                    else it.copy(sttProvider = null)
                                }
                            }
                        }
                    SwitchRow(stringResource(R.string.vb_private_fields), stringResource(R.string.vb_private_fields_summary), prefs.onDevicePrivateFields) { on ->
                        scope.launch { settings.updateDictation { it.copy(onDevicePrivateFields = on) } }
                    }
                }

                PreferenceCategory(stringResource(R.string.vb_speech_models))
                OnDeviceModels.all.forEach { model ->
                    val state = states[model.id]
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        Text("${modelName(model)} · ${Formatter.formatShortFileSize(ctx, model.totalBytes)}",
                            style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(modelDescription(model), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val status = when {
                            state?.progress != null -> stringResource(R.string.vb_model_progress, (state.progress * 100).toInt())
                            state?.installed == true && model == inUse -> stringResource(R.string.vb_model_status_in_use)
                            state?.installed == true -> stringResource(R.string.vb_model_status_installed)
                            else -> stringResource(R.string.vb_model_status_missing)
                        }
                        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 2.dp))
                        state?.progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) }
                        state?.error?.let { error ->
                            Text(
                                stringResource(
                                    when (error) {
                                        ModelError.NO_SPACE -> R.string.vb_model_err_space
                                        ModelError.NETWORK -> R.string.vb_model_err_network
                                        ModelError.CHECKSUM -> R.string.vb_model_err_checksum
                                        ModelError.IMPORT_MISSING -> R.string.vb_model_err_missing
                                        ModelError.IMPORT_FAILED -> R.string.vb_model_err_import
                                    }
                                ),
                                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall
                            )
                        }
                        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            when {
                                state?.progress != null ->
                                    if (store.canDownload) OutlinedButton(onClick = { store.cancel(model) }) { Text(stringResource(R.string.vb_model_stop)) }
                                state?.installed == true -> {
                                    if (model != inUse)
                                        Button(onClick = { scope.launch { settings.updateDictation { it.copy(onDeviceModel = model.id) } } }) {
                                            Text(stringResource(R.string.vb_model_use))
                                        }
                                    OutlinedButton(onClick = { store.delete(model) }) { Text(stringResource(R.string.vb_model_delete)) }
                                }
                                store.canDownload -> Button(onClick = { store.download(model) }) { Text(stringResource(R.string.vb_model_download)) }
                                else -> {
                                    OutlinedButton(onClick = {
                                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, model.pageUrl.toUri())) }
                                    }) { Text(stringResource(R.string.vb_model_page)) }
                                    Button(onClick = { importing = model; picker.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.vb_model_import)) }
                                }
                            }
                        }
                        if (!store.canDownload && state?.installed != true && state?.progress == null)
                            Text(stringResource(R.string.vb_model_import_help, model.files.joinToString("\n") { "• " + it.name }),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp))
                    }
                }
                Text(stringResource(R.string.vb_on_device_hinglish_note), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Text(stringResource(R.string.vb_model_source), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
