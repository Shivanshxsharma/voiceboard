// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import com.shivansh.voiceboard.ai.CleanupStyle
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import helium314.keyboard.latin.R
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.dialogs.ListPickerDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import kotlinx.coroutines.launch

/** Starting points from the spec: WhatsApp casual, Gmail formal, Slack clean. */
private val SUGGESTED = listOf(
    "com.whatsapp" to CleanupStyle.CASUAL,
    "com.google.android.gm" to CleanupStyle.FORMAL,
    "com.Slack" to CleanupStyle.CLEAN,
)

private data class App(val packageName: String, val label: String)

/** Apps the user can launch (visible through the <queries> launcher intent in the manifest). */
private fun launchableApps(ctx: Context): List<App> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .map { App(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
        .filter { it.packageName != ctx.packageName }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
}

private fun label(ctx: Context, packageName: String): String = try {
    ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(packageName, 0)).toString()
} catch (_: PackageManager.NameNotFoundException) {
    packageName
}

@Composable
fun PerAppScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val prefs by settings.dictation.collectAsState(initial = DictationPrefs())
    val scope = rememberCoroutineScope()
    val apps = remember { launchableApps(ctx) }
    var picking by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<String?>(null) }
    fun set(pkg: String, style: CleanupStyle?) = scope.launch {
        settings.updateDictation { p -> p.copy(perAppStyles = if (style == null) p.perAppStyles - pkg else p.perAppStyles + (pkg to style)) }
    }

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_per_app), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                Text(stringResource(R.string.vb_per_app_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
                prefs.perAppStyles.entries.sortedBy { label(ctx, it.key).lowercase() }.forEach { (pkg, style) ->
                    Preference(name = label(ctx, pkg), description = styleName(style), onClick = { editing = pkg }) {
                        TextButton(onClick = { set(pkg, null) }) { Text(stringResource(R.string.vb_per_app_remove)) }
                    }
                }
                val suggestions = SUGGESTED.filter { (pkg, _) -> pkg !in prefs.perAppStyles && apps.any { it.packageName == pkg } }
                if (suggestions.isNotEmpty()) {
                    PreferenceCategory(stringResource(R.string.vb_per_app_suggestions))
                    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { (pkg, style) ->
                            AssistChip(onClick = { set(pkg, style) }, label = { Text("${label(ctx, pkg)}: ${styleName(style)}") })
                        }
                    }
                }
                Button(onClick = { picking = true }, modifier = Modifier.padding(16.dp)) { Text(stringResource(R.string.vb_per_app_add)) }
            }
        }
    }
    if (picking) ListPickerDialog(
        onDismissRequest = { picking = false },
        items = apps.filter { it.packageName !in prefs.perAppStyles },
        onItemSelected = { app -> editing = app.packageName },
        title = { Text(stringResource(R.string.vb_per_app_add)) },
        getItemName = { it.label },
        showRadioButtons = false,
    )
    editing?.let { pkg ->
        ListPickerDialog(
            onDismissRequest = { editing = null },
            items = CleanupStyle.entries,
            selectedItem = prefs.perAppStyles[pkg],
            onItemSelected = { style -> set(pkg, style) },
            title = { Text(label(ctx, pkg)) },
            getItemName = { styleName(it) },
        )
    }
}
