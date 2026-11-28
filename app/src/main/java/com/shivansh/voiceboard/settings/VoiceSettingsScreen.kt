// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.shivansh.voiceboard.ai.CleanupQuality
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ondevice.ModelStore
import com.shivansh.voiceboard.ondevice.OnDeviceModels
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.ProviderPresets
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.ai.VoiceEngine
import com.shivansh.voiceboard.ai.VoiceRouting
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.getStringResourceOrName
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.latin.settings.Defaults
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.SettingsDestination
import helium314.keyboard.settings.dialogs.ListPickerDialog
import helium314.keyboard.settings.dialogs.ReorderDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import kotlinx.coroutines.launch

object VoiceBoardDestinations {
    const val VOICE = "voiceboard_voice"
    const val PROVIDER = "voiceboard_provider/"
    const val TIMINGS = "voiceboard_timings"
    const val ON_DEVICE = "voiceboard_on_device"
    const val GIPHY = "voiceboard_giphy"
    const val PRIVACY = "voiceboard_privacy"
    const val HISTORY = "voiceboard_history"
    const val PER_APP = "voiceboard_per_app"
    const val THEME = "voiceboard_theme"
}

/** Registers VoiceBoard's settings screens. Called from HeliBoard's SettingsNavHost. */
fun NavGraphBuilder.voiceBoardDestinations(onClickBack: () -> Unit, navigate: (String) -> Unit) {
    composable(VoiceBoardDestinations.VOICE) {
        VoiceSettingsScreen(
            onClickBack = onClickBack,
            onOpenProvider = { navigate(VoiceBoardDestinations.PROVIDER + it) },
            onOpenTimings = { navigate(VoiceBoardDestinations.TIMINGS) },
            onOpenOnDevice = { navigate(VoiceBoardDestinations.ON_DEVICE) },
            onOpenGiphy = { navigate(VoiceBoardDestinations.GIPHY) },
        )
    }
    composable(VoiceBoardDestinations.TIMINGS) {
        TimingsScreen(onClickBack = onClickBack)
    }
    composable(VoiceBoardDestinations.ON_DEVICE) {
        OnDeviceScreen(onClickBack = onClickBack)
    }
    composable(VoiceBoardDestinations.GIPHY) {
        GiphyScreen(onClickBack = onClickBack)
    }
    composable(VoiceBoardDestinations.PRIVACY) {
        PrivacyScreen(onClickBack = onClickBack, onOpenHistory = { navigate(VoiceBoardDestinations.HISTORY) })
    }
    composable(VoiceBoardDestinations.HISTORY) {
        HistoryScreen(onClickBack = onClickBack)
    }
    composable(VoiceBoardDestinations.PER_APP) {
        PerAppScreen(onClickBack = onClickBack)
    }
    composable(VoiceBoardDestinations.THEME) {
        ThemePickerScreen(onClickBack = onClickBack)
    }
    composable(VoiceBoardDestinations.PROVIDER + "{id}") {
        ProviderScreen(providerId = it.arguments?.getString("id").orEmpty(), onClickBack = onClickBack)
    }
}

/** The "Voice typing" row at the top of the main settings screen. */
@Composable
fun VoiceTypingSettingsEntry() {
    BrandHeader()
    Preference(
        name = stringResource(R.string.vb_voice_title),
        description = stringResource(if (BuildConfig.NETWORK_ENABLED) R.string.vb_voice_entry_summary else R.string.vb_on_device_summary),
        onClick = { SettingsDestination.navigateTo(VoiceBoardDestinations.VOICE) },
        icon = R.drawable.vb_ic_mic
    ) { NextScreenIcon() }
    ThemeEntry()
    Preference(
        name = stringResource(R.string.vb_privacy_title),
        description = stringResource(R.string.vb_privacy_entry_summary),
        onClick = { SettingsDestination.navigateTo(VoiceBoardDestinations.PRIVACY) },
        icon = R.drawable.vb_ic_shield
    ) { NextScreenIcon() }
}

/** A provider can be picked for a job when it is on, has a key, and has a model for that job. */
internal fun eligible(preset: ProviderPreset, config: ProviderConfig?, hasKey: Boolean, forStt: Boolean): Boolean {
    if (config?.enabled != true || !hasKey) return false
    return if (forStt) config.sttModel(preset) != null else config.llmModel(preset) != null
}

/** The user's order for display: primary first, then their saved order, then the rest. */
internal fun displayOrder(primary: String?, saved: List<String>, eligible: List<String>): List<String> =
    (listOfNotNull(primary) + saved + eligible).filter { it in eligible }.distinct()

@Composable
fun VoiceSettingsScreen(onClickBack: () -> Unit, onOpenProvider: (String) -> Unit, onOpenTimings: () -> Unit, onOpenOnDevice: () -> Unit, onOpenGiphy: () -> Unit) {
    val ctx = LocalContext.current
    val presets = remember { ProviderPresets.all(ctx) }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val secrets = remember { SecretStore.get(ctx) }
    val configs by settings.providerConfigs.collectAsState(initial = emptyMap())
    val routing by settings.routing.collectAsState(initial = VoiceRouting())
    val masked by secrets.masked.collectAsState(initial = emptyMap())
    val modelStates by remember { ModelStore.get(ctx) }.states.collectAsState()
    val dictation by settings.dictation.collectAsState(initial = DictationPrefs())
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf<String?>(null) } // "stt", "llm", "stt_order", "llm_order"

    val sttChoices = presets.filter { it.supportsStt && eligible(it, configs[it.id], it.id in masked, true) }
    val llmChoices = presets.filter { it.supportsLlm && eligible(it, configs[it.id], it.id in masked, false) }
    val installedModels = OnDeviceModels.all.filter { modelStates[it.id]?.installed == true }
    val modelInUse = OnDeviceModels.get(dictation.onDeviceModel)?.takeIf { it in installedModels } ?: installedModels.firstOrNull()
    val sttItems = sttChoices.map { it.id } + (if (modelInUse != null) listOf(VoiceRouting.ON_DEVICE) else emptyList())
    val onDeviceLabel = modelInUse?.let { ctx.getString(R.string.vb_on_device_choice, modelName(it)) }
    fun name(id: String) = when (id) {
        VoiceRouting.ON_DEVICE -> ctx.getString(R.string.vb_on_device_short)
        VoiceRouting.RULES -> ctx.getString(R.string.vb_rules_cleanup)
        else -> presets.firstOrNull { it.id == id }?.name ?: id
    }

    fun label(id: String?, forStt: Boolean): String? {
        if (id == VoiceRouting.ON_DEVICE) return onDeviceLabel
        if (id == VoiceRouting.RULES) return ctx.getString(R.string.vb_rules_cleanup)
        val preset = presets.firstOrNull { it.id == id } ?: return null
        val config = configs[preset.id] ?: ProviderConfig()
        val model = if (forStt) config.sttModel(preset)
            else routing.cleanupQuality.tier?.let { preset.llm?.modelFor(it)?.id } ?: config.llmModel(preset)
        return ctx.getString(R.string.vb_routing_value, preset.name, model ?: "?")
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_voice_title), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                Text(
                    stringResource(if (BuildConfig.NETWORK_ENABLED) R.string.vb_voice_intro else R.string.vb_offline_intro),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                if (!BuildConfig.NETWORK_ENABLED) {
                    // offline build: on-device speech + rule cleanup only
                    OnDeviceEntry(onDeviceLabel, onOpenOnDevice)
                    DictationSection { SettingsDestination.navigateTo(VoiceBoardDestinations.PER_APP) }
                    AdvancedSection(onOpenTimings)
                    return@Column
                }
                PreferenceCategory(stringResource(R.string.vb_voice_routing))
                Preference(
                    name = stringResource(R.string.vb_stt_provider),
                    description = label(routing.sttProvider, true)
                        ?: stringResource(if (sttItems.isEmpty()) R.string.vb_no_eligible_stt else R.string.vb_not_set),
                    onClick = { if (sttItems.isNotEmpty()) dialog = "stt" },
                )
                Preference(
                    name = stringResource(R.string.vb_cleanup_provider),
                    description = when (routing.cleanupProvider) {
                        VoiceRouting.NO_CLEANUP -> stringResource(R.string.vb_cleanup_none)
                        else -> label(routing.cleanupProvider, false)
                            ?: stringResource(R.string.vb_not_set)
                    },
                    onClick = { dialog = "llm" },
                )
                if (routing.cleanupProvider != VoiceRouting.NO_CLEANUP && routing.cleanupProvider != VoiceRouting.RULES)
                    Preference(
                        name = stringResource(R.string.vb_quality),
                        description = qualityName(routing.cleanupQuality) + " · " + qualitySummary(routing.cleanupQuality),
                        onClick = { dialog = "quality" },
                    )
                val sttPreset = presets.firstOrNull { it.id == routing.sttProvider }
                if (sttPreset?.stt?.singlePass == true && routing.cleanupProvider != VoiceRouting.NO_CLEANUP) {
                    SwitchRow(stringResource(R.string.vb_single_pass), stringResource(R.string.vb_single_pass_summary), routing.singlePass) { on ->
                        scope.launch { settings.updateRouting { it.copy(singlePass = on) } }
                    }
                }
                SwitchRow(stringResource(R.string.vb_fallback), stringResource(R.string.vb_fallback_summary), routing.fallback) { on ->
                    scope.launch { settings.updateRouting { it.copy(fallback = on) } }
                }
                if (routing.fallback && sttChoices.size > 1)
                    Preference(
                        name = stringResource(R.string.vb_stt_order),
                        description = displayOrder(routing.sttProvider, routing.sttOrder, sttChoices.map { it.id }).joinToString(" → ") { name(it) },
                        onClick = { dialog = "stt_order" },
                    )
                if (routing.fallback && routing.cleanupProvider != VoiceRouting.NO_CLEANUP && llmChoices.size > 1)
                    Preference(
                        name = stringResource(R.string.vb_cleanup_order),
                        description = displayOrder(routing.cleanupProvider, routing.cleanupOrder, llmChoices.map { it.id }).joinToString(" → ") { name(it) },
                        onClick = { dialog = "llm_order" },
                    )

                OnDeviceEntry(onDeviceLabel, onOpenOnDevice)

                DictationSection { SettingsDestination.navigateTo(VoiceBoardDestinations.PER_APP) }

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

                if (llmChoices.isNotEmpty()) TryCleanup(::name)

                OtherServicesSection(onOpenGiphy)

                AdvancedSection(onOpenTimings)

                Text(
                    stringResource(R.string.vb_generic_privacy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        }
    }

    when (dialog) {
        "stt" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = sttItems,
            selectedItem = routing.sttProvider,
            onItemSelected = { id -> scope.launch { settings.updateRouting { it.copy(sttProvider = id) } } },
            title = { Text(stringResource(R.string.vb_stt_provider)) },
            getItemName = { id -> label(id, true) ?: id },
        )
        "llm" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = listOf(VoiceRouting.NO_CLEANUP, VoiceRouting.RULES) + llmChoices.map { it.id },
            selectedItem = routing.cleanupProvider,
            onItemSelected = { id -> scope.launch { settings.updateRouting { it.copy(cleanupProvider = id) } } },
            title = { Text(stringResource(R.string.vb_cleanup_provider)) },
            getItemName = { id ->
                if (id == VoiceRouting.NO_CLEANUP) stringResource(R.string.vb_cleanup_none) else label(id, false) ?: id
            },
        )
        "quality" -> ListPickerDialog(
            onDismissRequest = { dialog = null },
            items = CleanupQuality.entries,
            selectedItem = routing.cleanupQuality,
            onItemSelected = { q -> scope.launch { settings.updateRouting { it.copy(cleanupQuality = q) } } },
            title = { Text(stringResource(R.string.vb_quality)) },
            getItemName = { qualityName(it) + " · " + qualitySummary(it) },
        )
        "stt_order" -> ReorderDialog(
            onDismissRequest = { dialog = null },
            onConfirmed = { list -> scope.launch { settings.updateRouting { it.copy(sttProvider = list.first(), sttOrder = list) } } },
            items = displayOrder(routing.sttProvider, routing.sttOrder, sttChoices.map { it.id }),
            getKey = { it },
            displayItem = { Text(label(it, true) ?: it) },
            title = { Text(stringResource(R.string.vb_order_summary)) },
        )
        "llm_order" -> ReorderDialog(
            onDismissRequest = { dialog = null },
            onConfirmed = { list -> scope.launch { settings.updateRouting { it.copy(cleanupProvider = list.first(), cleanupOrder = list) } } },
            items = displayOrder(routing.cleanupProvider, routing.cleanupOrder, llmChoices.map { it.id }),
            getKey = { it },
            displayItem = { Text(label(it, false) ?: it) },
            title = { Text(stringResource(R.string.vb_order_summary)) },
        )
    }
}

@Composable
internal fun qualityName(q: CleanupQuality) = stringResource(
    when (q) {
        CleanupQuality.FAST -> R.string.vb_quality_fast
        CleanupQuality.BALANCED -> R.string.vb_quality_balanced
        CleanupQuality.BEST -> R.string.vb_quality_best
        CleanupQuality.CUSTOM -> R.string.vb_quality_custom
    }
)

@Composable
internal fun qualitySummary(q: CleanupQuality) = stringResource(
    when (q) {
        CleanupQuality.FAST -> R.string.vb_quality_fast_summary
        CleanupQuality.BALANCED -> R.string.vb_quality_balanced_summary
        CleanupQuality.BEST -> R.string.vb_quality_best_summary
        CleanupQuality.CUSTOM -> R.string.vb_quality_custom_summary
    }
)

/** Row that opens the on-device voice screen; shows the model in use. */
@Composable
private fun OnDeviceEntry(modelLabel: String?, onClick: () -> Unit) {
    Preference(
        name = stringResource(R.string.vb_on_device_title),
        description = modelLabel ?: stringResource(R.string.vb_on_device_summary),
        onClick = onClick,
    ) { NextScreenIcon() }
}

@Composable
internal fun SwitchRow(name: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            if (description != null)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** Runs the real cleanup chain on typed text, so cleanup can be checked before dictation. Network only on tap. */
@Composable
private fun TryCleanup(providerName: (String) -> String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine = remember { VoiceEngine(ctx) }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val prefs by settings.dictation.collectAsState(initial = DictationPrefs())
    val sample = stringResource(R.string.vb_try_cleanup_sample)
    var input by remember { mutableStateOf(sample) }
    var busy by remember { mutableStateOf(false) }
    var output by remember { mutableStateOf<Pair<Boolean, String>?>(null) }

    PreferenceCategory(stringResource(R.string.vb_try_cleanup))
    Text(stringResource(R.string.vb_try_cleanup_summary), style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
    OutlinedTextField(
        value = input,
        onValueChange = { input = it },
        label = { Text(stringResource(R.string.vb_try_cleanup_input)) },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
    )
    Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !busy && input.isNotBlank(), onClick = {
            scope.launch {
                busy = true
                val start = System.nanoTime()
                val result = engine.cleanup(engine.plan(prefs), input, prefs, appName = null)
                val seconds = (System.nanoTime() - start) / 1e9
                output = when {
                    result == null -> false to ctx.getString(R.string.vb_try_cleanup_skipped)
                    result.isSuccess -> {
                        val r = result.getOrThrow()
                        val notes = r.failed.joinToString("\n") {
                            ctx.getString(R.string.vb_try_cleanup_fallback, providerName(it.providerId), errorText(ctx, it.error).lines().first(), providerName(r.providerId))
                        }
                        true to (r.value + "\n\n" + ctx.getString(R.string.vb_try_cleanup_result, providerName(r.providerId), seconds) +
                            (if (notes.isNotEmpty()) "\n$notes" else ""))
                    }
                    else -> false to errorText(ctx, result.exceptionOrNull()!!)
                }
                busy = false
            }
        }) { Text(stringResource(R.string.vb_try_cleanup_run)) }
        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
    output?.let { (ok, text) -> ResultLine(ok, text, Modifier.padding(16.dp)) }
}

/** "Theme" row on the main settings screen: current colours and key shape. */
@Composable
private fun ThemeEntry() {
    val ctx = LocalContext.current
    val prefs = ctx.prefs()
    val night = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES &&
        prefs.getBoolean(Settings.PREF_THEME_DAY_NIGHT, Defaults.PREF_THEME_DAY_NIGHT)
    val theme = if (night) prefs.getString(Settings.PREF_THEME_COLORS_NIGHT, Defaults.PREF_THEME_COLORS_NIGHT)!!
        else prefs.getString(Settings.PREF_THEME_COLORS, Defaults.PREF_THEME_COLORS)!!
    val rounded = prefs.getString(Settings.PREF_THEME_STYLE, Defaults.PREF_THEME_STYLE) == helium314.keyboard.keyboard.KeyboardTheme.STYLE_ROUNDED
    Preference(
        name = stringResource(R.string.vb_theme),
        description = stringResource(R.string.vb_theme_entry_summary, theme.getStringResourceOrName("theme_name_", ctx),
            stringResource(if (rounded) R.string.vb_theme_style_rounded else R.string.vb_theme_style_square)),
        onClick = { SettingsDestination.navigateTo(VoiceBoardDestinations.THEME) },
        icon = R.drawable.ic_settings_appearance,
    ) { NextScreenIcon() }
}
