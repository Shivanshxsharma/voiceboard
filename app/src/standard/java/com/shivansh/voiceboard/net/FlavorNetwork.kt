// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderFactory
import com.shivansh.voiceboard.ai.ProviderGateway
import com.shivansh.voiceboard.gif.GifFeature
import com.shivansh.voiceboard.ondevice.ModelDownloader

/** Network access for the standard flavor. Nothing here runs unless the user starts an action. */
object FlavorNetwork {
    val gateway: ProviderGateway? by lazy { HttpProviderGateway(Http.client) }
    val factory: ProviderFactory? by lazy { HttpProviderFactory(Http.client) }
    val downloader: ModelDownloader? by lazy { HttpModelDownloader(Http.client) }
    val gifs: GifFeature? by lazy { com.shivansh.voiceboard.gif.GiphyGifs() }
}
