// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.shivansh.voiceboard.ai.SettingsBackup
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Export / import VoiceBoard's settings as JSON. Keys only on explicit opt-in, with a warning. */
@Composable
internal fun BackupRow() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val secrets = remember { SecretStore.get(ctx) }
    var includeKeys by remember { mutableStateOf(false) }
    var warnKeys by remember { mutableStateOf(false) }

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                val text = SettingsBackup.export(settings, secrets, includeKeys)
                withContext(Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }
            }.isSuccess
            Toast.makeText(ctx, if (ok) R.string.vb_export_done else R.string.vb_import_failed, Toast.LENGTH_SHORT).show()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val message = runCatching {
                val text = withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
                }
                val keys = SettingsBackup.apply(SettingsBackup.parse(text), settings, secrets)
                if (keys > 0) ctx.getString(R.string.vb_import_done_keys, keys) else ctx.getString(R.string.vb_import_done)
            }.getOrElse { ctx.getString(R.string.vb_import_failed) }
            Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(stringResource(R.string.vb_backup_title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.vb_backup_summary), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (BuildConfig.NETWORK_ENABLED)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = includeKeys, onCheckedChange = { on -> if (on) warnKeys = true else includeKeys = false })
                Text(stringResource(R.string.vb_export_keys), style = MaterialTheme.typography.bodyMedium)
            }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            OutlinedButton(onClick = { exporter.launch("voiceboard-settings.json") }) { Text(stringResource(R.string.vb_export)) }
            OutlinedButton(onClick = { importer.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text(stringResource(R.string.vb_import)) }
        }
    }
    if (warnKeys) ConfirmationDialog(
        onDismissRequest = { warnKeys = false },
        onConfirmed = { includeKeys = true },
        title = { Text(stringResource(R.string.vb_export_keys)) },
        content = { Text(stringResource(R.string.vb_export_keys_warning)) },
    )
}
