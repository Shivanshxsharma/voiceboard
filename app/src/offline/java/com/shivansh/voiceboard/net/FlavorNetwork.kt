// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderFactory
import com.shivansh.voiceboard.ai.ProviderGateway

/** The offline flavor has no network code and no INTERNET permission. */
object FlavorNetwork {
    val gateway: ProviderGateway? = null
    val factory: ProviderFactory? = null
}
