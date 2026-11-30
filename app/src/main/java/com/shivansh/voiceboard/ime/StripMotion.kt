// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.ime

import android.view.View
import android.view.ViewGroup

/** Small, quick motions for the strip above the keys (called from HeliBoard's SuggestionStripView). */
object StripMotion {
    /**
     * Fades [view] in as the toolbar and the suggestions swap places (Gboard-style auto show / hide).
     * Toolbar buttons also rise a few pixels, one after another, so the row settles in rather than pops.
     */
    @JvmStatic fun reveal(view: View) {
        if (!view.isAttachedToWindow) return
        val dp = view.resources.displayMetrics.density
        view.animate().cancel()
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(160).setInterpolator(VB_EASE).start()
        val row = ((view as? ViewGroup)?.getChildAt(0) as? ViewGroup)?.takeIf { view is android.widget.HorizontalScrollView } ?: return
        for (i in 0 until row.childCount) {
            val key = row.getChildAt(i)
            key.animate().cancel()
            key.translationY = 5 * dp
            key.animate().translationY(0f).setStartDelay(i * 18L).setDuration(200).setInterpolator(VB_EASE).start()
        }
    }
}
