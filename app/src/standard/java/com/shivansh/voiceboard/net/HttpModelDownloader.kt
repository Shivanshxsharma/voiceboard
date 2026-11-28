// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ondevice.ModelDownloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Model downloads: big files, so no overall time limit, and resumable with HTTP Range. */
class HttpModelDownloader(client: OkHttpClient) : ModelDownloader {
    private val client = client.newBuilder()
        .callTimeout(0, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    override suspend fun download(url: String, partial: File, onBytes: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val have = partial.length()
        val request = Request.Builder().url(url).apply { if (have > 0) header("Range", "bytes=$have-") }.build()
        client.newCall(request).execute().use { response ->
            val append = response.code == 206
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            var written = if (append) have else 0L
            FileOutputStream(partial, append).use { out ->
                response.body.byteStream().use { input ->
                    val buffer = ByteArray(1 shl 16)
                    var lastReport = 0L
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        written += n
                        if (written - lastReport > 512 * 1024) { onBytes(written); lastReport = written }
                    }
                }
            }
            onBytes(written)
        }
    }
}
