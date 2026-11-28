// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.latin.utils

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable

@Composable
fun Theme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    // VoiceBoard: brand colours and type instead of HeliBoard's dynamic colours
    com.shivansh.voiceboard.theme.VoiceBoardBrandTheme(dark, content)
}

const val previewDark = true
