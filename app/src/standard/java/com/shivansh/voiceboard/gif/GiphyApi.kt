// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.gif

import android.os.Build
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.net.Http
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/** One GIF from GIPHY: a small animated preview for the grid and a bigger file to send. */
data class Gif(
    val id: String,
    val title: String,
    /** giphy.com page, used as the link when an app can't take the GIF itself. */
    val pageUrl: String,
    val previewUrl: String,
    val previewWidth: Int,
    val previewHeight: Int,
    val sendUrl: String,
)

data class GifPage(val gifs: List<Gif>, val nextOffset: Int?)

/**
 * GIPHY API v1 (https://developers.giphy.com/docs/api). Only called when the user opens the GIF tab
 * or searches. No analytics pingbacks or user ids are sent.
 */
class GiphyApi(private val client: OkHttpClient, private val baseUrl: String = "https://api.giphy.com/v1/gifs") {

    suspend fun trending(key: String, offset: Int, rating: String): GifPage = page("trending", key, null, offset, rating)

    suspend fun search(key: String, query: String, offset: Int, rating: String): GifPage = page("search", key, query, offset, rating)

    private suspend fun page(path: String, key: String, query: String?, offset: Int, rating: String): GifPage {
        val url = "$baseUrl/$path".toHttpUrl().newBuilder()
            .addQueryParameter("api_key", key)
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("rating", rating)
            .apply { if (query != null) addQueryParameter("q", query.take(50)) }
            .build()
        val body = Http.execute(client, Request.Builder().url(url).get().build(), key)
        return parse(body, offset)
    }

    companion object {
        const val PAGE_SIZE = 24

        fun parse(body: String, offset: Int, animatedWebp: Boolean = Build.VERSION.SDK_INT >= 28): GifPage {
            val root = runCatching { Http.json.parseToJsonElement(body) }.getOrNull() as? JsonObject
                ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "GIPHY answer is not JSON")
            val data = root["data"] as? JsonArray
                ?: throw ProviderException(ProviderErrorKind.BAD_RESPONSE, detail = "No GIFs in the answer")
            val gifs = data.mapNotNull { (it as? JsonObject)?.let { o -> gif(o, animatedWebp) } }
            val pagination = root["pagination"] as? JsonObject
            val total = (pagination?.get("total_count") as? JsonPrimitive)?.intOrNull
            val count = (pagination?.get("count") as? JsonPrimitive)?.intOrNull ?: data.size
            val next = offset + count
            return GifPage(gifs, next.takeIf { count > 0 && (total == null || next < total) })
        }

        private fun gif(o: JsonObject, animatedWebp: Boolean): Gif? {
            fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
            val images = o["images"] as? JsonObject ?: return null
            fun rendition(name: String) = images[name] as? JsonObject
            val fixed = rendition("fixed_width") ?: return null
            // animated WebP is much smaller, but Android only decodes it from Android 9 on
            val preview = (if (animatedWebp) fixed.str("webp") else rendition("fixed_width_downsampled")?.str("url"))
                ?: fixed.str("url") ?: return null
            val send = rendition("downsized")?.str("url") ?: rendition("original")?.str("url") ?: fixed.str("url") ?: return null
            return Gif(
                id = o.str("id") ?: return null,
                title = o.str("title") ?: "GIF",
                pageUrl = o.str("url") ?: send,
                previewUrl = preview,
                previewWidth = fixed.str("width")?.toIntOrNull() ?: 200,
                previewHeight = fixed.str("height")?.toIntOrNull() ?: 200,
                sendUrl = send,
            )
        }
    }
}
