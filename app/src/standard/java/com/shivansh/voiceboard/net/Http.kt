// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.security.SecretStore
import helium314.keyboard.latin.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/** Shared HTTP plumbing: one client, cancellable calls, one retry on network errors, error mapping. */
object Http {
    const val TIMEOUT_SECONDS = 30L

    /** No cache, no cookies, no logging interceptor (keys and audio must never reach a log). */
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .writeTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false) // we retry ourselves, exactly once
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", "VoiceBoard/${BuildConfig.VERSION_NAME}").build())
            }
            .build()
    }

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /**
     * Runs [request] and returns the body of a 2xx response. Retries once on a network error
     * (not on a timeout and never on an HTTP error). Throws [ProviderException].
     */
    suspend fun execute(client: OkHttpClient, request: Request, apiKey: String?): String {
        var attempt = 0
        while (true) {
            try {
                return client.newCall(request).await().use { response -> bodyOrThrow(response, apiKey) }
            } catch (e: ProviderException) {
                throw e
            } catch (e: IOException) {
                val timeout = e is SocketTimeoutException || e is InterruptedIOException
                if (timeout) throw ProviderException(ProviderErrorKind.TIMEOUT)
                if (attempt++ >= 1) throw ProviderException(ProviderErrorKind.NETWORK, detail = e.javaClass.simpleName)
            }
        }
    }

    private fun bodyOrThrow(response: Response, apiKey: String?): String {
        val body = response.body.string()
        if (response.isSuccessful) return body
        val detail = errorMessage(body)?.let { scrub(it, apiKey) }
        val code = response.code
        val kind = when {
            code == 401 || code == 403 -> ProviderErrorKind.INVALID_KEY
            // Gemini answers a bad key with 400 "API key not valid"
            code == 400 && detail?.contains("api key", ignoreCase = true) == true -> ProviderErrorKind.INVALID_KEY
            code == 429 -> ProviderErrorKind.RATE_LIMITED
            code == 404 -> ProviderErrorKind.NOT_FOUND
            code == 408 -> ProviderErrorKind.TIMEOUT
            code in 400..499 -> ProviderErrorKind.BAD_REQUEST
            else -> ProviderErrorKind.SERVER
        }
        throw ProviderException(kind, code, detail)
    }

    /** Pulls a human-readable message out of the common error body shapes. */
    fun errorMessage(body: String): String? {
        // Gemini's OpenAI-compatible endpoint sometimes wraps the error object in an array
        val root = runCatching { json.parseToJsonElement(body) }.getOrNull()
            .let { if (it is JsonArray) it.firstOrNull() else it }
        fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.contentOrNull
        val message = when (root) {
            is JsonObject -> {
                val error = root["error"]
                (error as? JsonObject)?.get("message").text()
                    ?: error.text()
                    ?: root["message"].text()
                    ?: root["detail"].text()
                    ?: (root["detail"] as? JsonObject)?.get("message").text()
            }
            else -> null
        } ?: body.takeIf { it.isNotBlank() && !it.trimStart().startsWith("<") }
        return message?.trim()?.replace(Regex("\\s+"), " ")?.take(200)
    }

    /** Never echo the key back, even partially masked by the provider. */
    fun scrub(text: String, apiKey: String?): String {
        if (apiKey.isNullOrBlank()) return text
        return text.replace(apiKey.trim(), SecretStore.mask(apiKey))
    }

    fun Request.Builder.bearer(apiKey: String?): Request.Builder =
        if (apiKey.isNullOrBlank()) this else header("Authorization", "Bearer ${apiKey.trim()}")
}

/** Cancellable await for an OkHttp call. */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, value, _ -> value.close() }
        }
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
}
