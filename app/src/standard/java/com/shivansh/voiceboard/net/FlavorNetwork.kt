// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderGateway

/** Network access for the standard flavor. Nothing here runs unless the user starts an action. */
object FlavorNetwork {
    val gateway: ProviderGateway? by lazy { HttpProviderGateway(Http.client) }
}
