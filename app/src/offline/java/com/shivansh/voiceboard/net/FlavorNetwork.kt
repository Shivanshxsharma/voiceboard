// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderFactory
import com.shivansh.voiceboard.ai.ProviderGateway
import com.shivansh.voiceboard.gif.GifFeature
import com.shivansh.voiceboard.ondevice.ModelDownloader

/** The offline flavor has no network code and no INTERNET permission. */
object FlavorNetwork {
    val gateway: ProviderGateway? = null
    val factory: ProviderFactory? = null
    val downloader: ModelDownloader? = null
    val gifs: GifFeature? = null
}
