// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import com.shivansh.voiceboard.ai.VoiceBoardSettings
import com.shivansh.voiceboard.net.FlavorNetwork
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.settings.SearchSettingsScreen
import helium314.keyboard.settings.dialogs.ListPickerDialog
import helium314.keyboard.settings.preferences.Preference
import helium314.keyboard.settings.preferences.PreferenceCategory
import helium314.keyboard.settings.preferences.PreferenceGroup
import kotlinx.coroutines.launch

const val GIPHY_KEY_ID = "giphy"
private const val GIPHY_KEY_URL = "https://developers.giphy.com/dashboard/"
private val RATINGS = listOf("g", "pg", "pg-13", "r")

/** "Other services" on the Voice typing screen (standard flavor only). */
@Composable
internal fun OtherServicesSection(onOpenGiphy: () -> Unit) {
    val ctx = LocalContext.current
    val masked by remember { SecretStore.get(ctx) }.masked.collectAsState(initial = emptyMap())
    val rating by remember { VoiceBoardSettings.get(ctx) }.gifRating.collectAsState(initial = VoiceBoardSettings.DEFAULT_GIF_RATING)
    PreferenceCategory(stringResource(R.string.vb_other_services))
    PreferenceGroup {
    Preference(
        name = stringResource(R.string.vb_giphy),
        description = masked[GIPHY_KEY_ID]?.let { stringResource(R.string.vb_giphy_summary_on, it, rating.uppercase()) }
            ?: stringResource(R.string.vb_giphy_summary_off),
        onClick = onOpenGiphy,
    ) { NextScreenIcon() }
    }
}

@Composable
fun GiphyScreen(onClickBack: () -> Unit) {
    val ctx = LocalContext.current
    val secrets = remember { SecretStore.get(ctx) }
    val settings = remember { VoiceBoardSettings.get(ctx) }
    val masked by secrets.masked.collectAsState(initial = null)
    val rating by settings.gifRating.collectAsState(initial = VoiceBoardSettings.DEFAULT_GIF_RATING)
    val scope = rememberCoroutineScope()
    var keyInput by remember { mutableStateOf("") } // memory only, never saved state
    var showKey by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Pair<Boolean, String>?>(null) }
    var pickRating by remember { mutableStateOf(false) }
    val pad = Modifier.padding(horizontal = 16.dp)

    SearchSettingsScreen(onClickBack = onClickBack, title = stringResource(R.string.vb_giphy), settings = emptyList()) {
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) { innerPadding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(innerPadding)) {
                Text(stringResource(R.string.vb_giphy_intro), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = pad.padding(vertical = 12.dp))
                PreferenceCategory(stringResource(R.string.vb_api_key))
                val saved = masked?.get(GIPHY_KEY_ID)
                if (secrets.isLocked()) {
                    Text(stringResource(R.string.vb_locked), modifier = pad)
                } else if (saved != null) {
                    Row(pad.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.vb_api_key_saved), style = MaterialTheme.typography.bodyMedium)
                            Text(saved, style = MaterialTheme.typography.bodyLarge)
                        }
                        TextButton(onClick = {
                            scope.launch { secrets.remove(GIPHY_KEY_ID) }
                            result = null
                        }) { Text(stringResource(R.string.vb_key_remove)) }
                    }
                    Row(pad.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(enabled = !busy, onClick = {
                            scope.launch {
                                busy = true
                                val key = secrets.get(GIPHY_KEY_ID)
                                val gifs = FlavorNetwork.gifs
                                result = when {
                                    key == null -> false to ctx.getString(R.string.vb_need_key)
                                    gifs == null -> false to ctx.getString(R.string.vb_no_network_build)
                                    else -> gifs.testKey(key).fold({ true to ctx.getString(R.string.vb_test_ok) }, { e ->
                                        false to (if ((e as? com.shivansh.voiceboard.ai.ProviderException)?.kind == com.shivansh.voiceboard.ai.ProviderErrorKind.INVALID_KEY)
                                            ctx.getString(R.string.vb_gif_bad_key) else errorText(ctx, e))
                                    })
                                }
                                busy = false
                            }
                        }) { Text(stringResource(R.string.vb_test_key)) }
                        if (busy) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    }
                } else {
                    OutlinedTextField(
                        value = keyInput,
                        onValueChange = { keyInput = it.trim() },
                        label = { Text(stringResource(R.string.vb_api_key)) },
                        singleLine = true,
                        visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                        trailingIcon = {
                            Row {
                                IconButton(onClick = {
                                    ctx.getSystemService(ClipboardManager::class.java)?.primaryClip?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.coerceToText(ctx)?.let { keyInput = it.toString().trim() }
                                }) { Icon(painterResource(R.drawable.vb_ic_paste), stringResource(R.string.vb_key_paste)) }
                                IconButton(onClick = { showKey = !showKey }) {
                                    Icon(painterResource(if (showKey) R.drawable.vb_ic_visibility_off else R.drawable.vb_ic_visibility),
                                        stringResource(if (showKey) R.string.vb_key_hide else R.string.vb_key_show))
                                }
                            }
                        },
                        modifier = pad.fillMaxWidth()
                    )
                    Button(enabled = keyInput.isNotBlank(), modifier = pad.padding(top = 8.dp), onClick = {
                        val key = keyInput
                        scope.launch {
                            secrets.put(GIPHY_KEY_ID, key)
                            Toast.makeText(ctx, R.string.vb_key_saved_toast, Toast.LENGTH_SHORT).show()
                        }
                        keyInput = ""
                        showKey = false
                    }) { Text(stringResource(R.string.vb_key_save)) }
                }
                result?.let { (ok, message) -> ResultLine(ok, message, pad.padding(top = 8.dp)) }
                OutlinedButton(
                    onClick = { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, GIPHY_KEY_URL.toUri())) } },
                    modifier = pad.padding(top = 8.dp)
                ) { Text(stringResource(R.string.vb_giphy_get_key)) }

                PreferenceCategory(stringResource(R.string.vb_gif_rating))
                Preference(name = stringResource(R.string.vb_gif_rating), description = rating.uppercase(), onClick = { pickRating = true })

                PreferenceCategory(stringResource(R.string.vb_privacy))
                Text(stringResource(R.string.vb_giphy_privacy), style = MaterialTheme.typography.bodyMedium, modifier = pad)
                Text(stringResource(R.string.vb_gif_powered_by), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary, modifier = pad.padding(top = 12.dp))
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    if (pickRating) ListPickerDialog(
        onDismissRequest = { pickRating = false },
        items = RATINGS,
        selectedItem = rating,
        onItemSelected = { r -> scope.launch { settings.setGifRating(r) } },
        title = { Text(stringResource(R.string.vb_gif_rating)) },
        getItemName = { it.uppercase() },
    )
}
