// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.settings

import android.app.Activity
import android.os.Handler
import android.os.Looper
import helium314.keyboard.settings.SettingsDestination

/** Intent extra: a Vboard settings screen to open right away (used by the keyboard's Theme button). */
const val EXTRA_OPEN_SCREEN = "vboard_open_screen"

private val OPENABLE = setOf(VoiceBoardDestinations.THEME, VoiceBoardDestinations.VOICE)

/** Called from SettingsActivity.onCreate. Only known Vboard screens can be opened this way. */
fun openRequestedScreen(activity: Activity) {
    val target = activity.intent?.getStringExtra(EXTRA_OPEN_SCREEN) ?: return
    activity.intent.removeExtra(EXTRA_OPEN_SCREEN)
    if (target !in OPENABLE) return
    // the nav host is composed on the first frame; navigating before that would be lost
    Handler(Looper.getMainLooper()).postDelayed({ SettingsDestination.navigateTo(target) }, 250)
}
