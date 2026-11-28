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
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.ai.VoiceRouting
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ListPickerDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import kotlinx.coroutines.launch

object VoiceBoardDestinations {
    const val VOICE = "voiceboard_voice"
    const val PROVIDER = "voiceboard_provider/"
}

/** Registers VoiceBoard's settings screens. Called from HeliBoard's SettingsNavHost. */
fun NavGraphBuilder.voiceBoardDestinations(onClickBack: () -> Unit, navigate: (String) -> Unit) {
    composable(VoiceBoardDestinations.VOICE) {
        VoiceSettingsScreen(onClickBack = onClickBack, onOpenProvider = { navigate(VoiceBoardDestinations.PROVIDER + it) })
    }
    composable(VoiceBoardDestinations.PROVIDER + "{id}") {
        ProviderScreen(providerId = it.arguments?.getString("id").orEmpty(), onClickBack = onClickBack)
    }
}

/** The "Voice typing" row at the top of the main settings screen. */
@Composable
fun VoiceTypingSettingsEntry() {
    if (!BuildConfig.NETWORK_ENABLED) return // the offline flavor gets on-device voice in a later phase
    Preference(
        name = stringResource(R.string.vb_voice_title),
        description = stringResource(R.string.vb_voice_entry_summary),
        onClick = { SettingsDestination.navigateTo(VoiceBoardDestinations.VOICE) },
        icon = R.drawable.vb_ic_mic
    ) { NextScreenIcon() }
}

/** A provider can be picked for a job when it is on, has a key, and has a model for that job. */
internal fun eligible(preset: ProviderPreset, config: ProviderConfig?, hasKey: Boolean, forStt: Boolean): Boolean {
    if (config?.enabled != true || !hasKey) return false
    return if (forStt) config.sttModel(preset) != null else config.llmModel(preset) != null
}

@Composable
fun VoiceSettingsScreen(onClickBack: () -> Unit, onOpenProvider: (String) -> Unit) {
    val ctx = LocalContext.current
    val presets = remember { ProviderPresets.all(ctx) }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val secrets = remember { SecretStore.get(ctx) }
    val configs by settings.providerConfigs.collectAsState(initial = emptyMap())
    val routing by settings.routing.collectAsState(initial = VoiceRouting())
    val masked by secrets.masked.collectAsState(initial = emptyMap())
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf<String?>(null) } // "stt" or "llm"

    val sttChoices = presets.filter { it.supportsStt && eligible(it, configs[it.id], it.id in masked, true) }
    val llmChoices = presets.filter { it.supportsLlm && eligible(it, configs[it.id], it.id in masked, false) }

    fun label(id: String?, forStt: Boolean): String? {
        val preset = presets.firstOrNull { it.id == id } ?: return null
        val config = configs[preset.id] ?: ProviderConfig()
        val model = if (forStt) config.sttModel(preset) else config.llmModel(preset)
        return ctx.getString(R.string.vb_routing_value, preset.name, model ?: "?")
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_voice_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                Text(
                    stringResource(R.string.vb_voice_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                PreferenceCategory(stringResource(R.string.vb_voice_routing))
                Preference(
                    name = stringResource(R.string.vb_stt_provider),
                    description = label(routing.sttProvider, true)
                        ?: stringResource(if (sttChoices.isEmpty()) R.string.vb_no_eligible_stt else R.string.vb_not_set),
                    onClick = { if (sttChoices.isNotEmpty()) picking = "stt" },
                )
                Preference(
                    name = stringResource(R.string.vb_cleanup_provider),
                    description = when (routing.cleanupProvider) {
                        VoiceRouting.NO_CLEANUP -> stringResource(R.string.vb_cleanup_none)
                        else -> label(routing.cleanupProvider, false)
                            ?: stringResource(if (llmChoices.isEmpty()) R.string.vb_no_eligible_llm else R.string.vb_not_set)
                    },
                    onClick = { if (llmChoices.isNotEmpty()) picking = "llm" },
                )
                PreferenceCategory(stringResource(R.string.vb_providers))
                presets.forEach { preset ->
                    val config = configs[preset.id]
                    val key = masked[preset.id]
                    val status = when {
                        config?.enabled == true && key != null -> stringResource(R.string.vb_provider_status_key, key)
                        config?.enabled == true -> stringResource(R.string.vb_provider_status_no_key)
                        key != null -> stringResource(R.string.vb_provider_status_off_key, key)
                        else -> stringResource(R.string.vb_provider_status_off)
                    }
                    val caps = stringResource(if (preset.supportsStt) R.string.vb_cap_stt_llm else R.string.vb_cap_llm)
                    Preference(
                        name = preset.name,
                        description = "$status\n$caps",
                        onClick = { onOpenProvider(preset.id) },
                    ) { NextScreenIcon() }
                }
                Text(
                    stringResource(R.string.vb_generic_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }

    when (picking) {
        "stt" -> ListPickerDialog(
            onDismissRequest = { picking = null },
            items = sttChoices.map { it.id },
            selectedItem = routing.sttProvider,
            onItemSelected = { id -> scope.launch { settings.updateRouting { it.copy(sttProvider = id) } } },
            title = { Text(stringResource(R.string.vb_stt_provider)) },
            getItemName = { id -> label(id, true) ?: id },
        )
        "llm" -> ListPickerDialog(
            onDismissRequest = { picking = null },
            items = listOf(VoiceRouting.NO_CLEANUP) + llmChoices.map { it.id },
            selectedItem = routing.cleanupProvider,
            onItemSelected = { id -> scope.launch { settings.updateRouting { it.copy(cleanupProvider = id) } } },
            title = { Text(stringResource(R.string.vb_cleanup_provider)) },
            getItemName = { id ->
                if (id == VoiceRouting.NO_CLEANUP) stringResource(R.string.vb_cleanup_none) else label(id, false) ?: id
            },
        )
    }
}
