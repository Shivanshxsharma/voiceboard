// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.content.Context
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import helium314.keyboard.latin.R
import helium314.keyboard.latin.common.Links
import helium314.keyboard.settings.Setting
import helium314.keyboard.settings.preferences.Preference

/** VoiceBoard settings keys that have no stored value. */
object VoiceBoardSettingsWithoutKey {
    const val CREDITS = "voiceboard_credits"
}

/** About-screen entries VoiceBoard adds on top of HeliBoard's (GPL-3.0 attribution). */
fun createVoiceBoardAboutSettings(context: Context) = listOf(
    Setting(context, VoiceBoardSettingsWithoutKey.CREDITS, R.string.voiceboard_credits_title, R.string.voiceboard_credits_summary) {
        val ctx = LocalContext.current
        Preference(
            name = it.title,
            description = it.description,
            onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Links.GITHUB.toUri())) },
            icon = R.drawable.ic_settings_about_github
        )
    },
)
