// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import helium314.keyboard.latin.R

/**
 * A keyboard can't show a permission dialog itself, so the mic key opens this invisible activity,
 * which asks for RECORD_AUDIO and closes again. The user then taps the mic once more.
 */
class MicPermissionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            finish()
            return
        }
        if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST) return
        when {
            grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED ->
                Toast.makeText(this, R.string.vb_mic_granted, Toast.LENGTH_LONG).show()
            !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) -> {
                // "don't ask again": the only way left is the app's settings page
                Toast.makeText(this, R.string.vb_mic_denied_forever, Toast.LENGTH_LONG).show()
                runCatching {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            else -> Toast.makeText(this, R.string.vb_mic_denied, Toast.LENGTH_LONG).show()
        }
        finish()
    }

    companion object {
        private const val REQUEST = 7301

        fun start(context: Context) {
            context.startActivity(
                Intent(context, MicPermissionActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
            )
        }
    }
}
