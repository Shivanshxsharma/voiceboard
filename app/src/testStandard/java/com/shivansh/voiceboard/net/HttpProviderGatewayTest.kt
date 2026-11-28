// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.ProviderPresets
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HttpProviderGatewayTest {
    private lateinit var server: MockWebServer
    private val presets = ProviderPresets.parse(File("src/standard/assets/providers.json").readText()).associateBy { it.id }
    private val gateway = HttpProviderGateway(Http.client)
    private val key = "gsk_SECRETSECRETSECRET1234"

    @BeforeTest fun setUp() { server = MockWebServer(); server.start() }
    @AfterTest fun tearDown() { server.close() }

    /** The preset's real path (e.g. /openai/v1) on the mock server. */
    private fun baseUrl(preset: ProviderPreset) =
        server.url(java.net.URI(preset.baseUrl).path.ifEmpty { "/" }).toString()

    private fun respond(code: Int, body: String) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    private fun error(result: Result<*>): ProviderException = result.exceptionOrNull() as ProviderException

    @Test fun `lists models with the bearer key and strips the gemini prefix`() = runBlocking {
        respond(200, """{"object":"list","data":[{"id":"models/gemini-3.5-flash-lite"},{"id":"models/gemini-3.8-flash"},{"id":"models/gemini-3.5-flash-lite"}]}""")
        val models = gateway.listModels(baseUrl(presets.getValue("gemini")), key).getOrThrow()
        assertEquals(listOf("gemini-3.5-flash-lite", "gemini-3.8-flash"), models)
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/v1beta/openai/models", request.url.encodedPath)
        assertEquals("Bearer $key", request.headers["Authorization"])
    }

    @Test fun `groq style model list`() = runBlocking {
        respond(200, """{"object":"list","data":[{"id":"whisper-large-v3-turbo","object":"model"},{"id":"llama-3.3-70b-versatile","object":"model"}]}""")
        val result = gateway.testKey(presets.getValue("groq"), baseUrl(presets.getValue("groq")), key, null)
        assertEquals(2, result.getOrThrow())
        assertEquals("/openai/v1/models", server.takeRequest().url.encodedPath)
    }

    @Test fun `401 means invalid key, and is not retried`() = runBlocking {
        respond(401, """{"error":{"message":"Invalid API Key","type":"invalid_request_error","code":"invalid_api_key"}}""")
        val e = error(gateway.listModels(baseUrl(presets.getValue("groq")), key))
        assertEquals(ProviderErrorKind.INVALID_KEY, e.kind)
        assertEquals(401, e.httpCode)
        assertEquals("Invalid API Key", e.detail)
        assertEquals(1, server.requestCount)
    }

    @Test fun `gemini reports a bad key as 400`() = runBlocking {
        respond(400, """[{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}]""")
        respond(400, """{"error":{"code":400,"message":"API key not valid. Please pass a valid API key.","status":"INVALID_ARGUMENT"}}""")
        // both the array-wrapped and the plain error shape
        repeat(2) {
            val e = error(gateway.listModels(baseUrl(presets.getValue("gemini")), key))
            assertEquals(ProviderErrorKind.INVALID_KEY, e.kind)
            assertEquals("API key not valid. Please pass a valid API key.", e.detail)
        }
    }

    @Test fun `429 means rate limited`() = runBlocking {
        respond(429, """{"error":{"message":"Rate limit reached for model"}}""")
        assertEquals(ProviderErrorKind.RATE_LIMITED, error(gateway.listModels(baseUrl(presets.getValue("mistral")), key)).kind)
    }

    @Test fun `404 and 5xx`() = runBlocking {
        respond(404, "<html>not found</html>")
        respond(503, """{"message":"overloaded"}""")
        val notFound = error(gateway.listModels(baseUrl(presets.getValue("mistral")), key))
        assertEquals(ProviderErrorKind.NOT_FOUND, notFound.kind)
        assertEquals(null, notFound.detail) // HTML bodies are not shown
        val server503 = error(gateway.listModels(baseUrl(presets.getValue("mistral")), key))
        assertEquals(ProviderErrorKind.SERVER, server503.kind)
        assertEquals("overloaded", server503.detail)
    }

    @Test fun `the key is scrubbed from provider error messages`() = runBlocking {
        respond(401, """{"error":{"message":"Incorrect API key provided: $key. You can find your key at …"}}""")
        val e = error(gateway.listModels(baseUrl(presets.getValue("groq")), key))
        assertFalse(e.detail!!.contains(key))
        assertFalse(e.message!!.contains(key))
        assertTrue(e.detail!!.contains("gsk_…1234"))
    }

    @Test fun `completion key test for nvidia sends a tiny request`() = runBlocking {
        respond(200, """{"id":"x","object":"chat.completion","choices":[{"index":0,"message":{"role":"assistant","content":"OK"},"finish_reason":"stop"}]}""")
        val nvidia = presets.getValue("nvidia")
        val result = gateway.testKey(nvidia, baseUrl(nvidia), key, nvidia.llm!!.defaultModel)
        assertTrue(result.isSuccess)
        assertEquals(null, result.getOrThrow())
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/v1/chat/completions", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("nvidia/nemotron-3.5-lightning-30b-a3b", body["model"]!!.jsonPrimitive.content)
        assertEquals("8", body["max_tokens"]!!.jsonPrimitive.content)
        assertFalse("thinking" in body)
    }

    @Test fun `zai key test turns thinking off`() = runBlocking {
        respond(200, """{"choices":[{"message":{"content":"OK"}}]}""")
        val zai = presets.getValue("zai")
        assertTrue(gateway.testKey(zai, baseUrl(zai), key, "glm-4.7-flash").isSuccess)
        val request = server.takeRequest()
        assertEquals("/api/paas/v4/chat/completions", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        assertEquals("disabled", (body["thinking"] as JsonObject)["type"]!!.jsonPrimitive.content)
    }

    @Test fun `completion key test needs a model and a choices array`() = runBlocking {
        val nvidia = presets.getValue("nvidia")
        assertEquals(ProviderErrorKind.BAD_REQUEST, error(gateway.testKey(nvidia, baseUrl(nvidia), key, " ")).kind)
        assertEquals(0, server.requestCount)
        respond(200, """{"weird":true}""")
        assertEquals(ProviderErrorKind.BAD_RESPONSE, error(gateway.testKey(nvidia, baseUrl(nvidia), key, "m")).kind)
    }

    @Test fun `a slow provider is a timeout`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body("{}").headersDelay(2, TimeUnit.SECONDS).build())
        val fast = HttpProviderGateway(OkHttpClient.Builder().readTimeout(300, TimeUnit.MILLISECONDS).build())
        assertEquals(ProviderErrorKind.TIMEOUT, error(fast.listModels(baseUrl(presets.getValue("groq")), key)).kind)
    }

    @Test fun `a dead server is a network error after one retry`() = runBlocking {
        val url = baseUrl(presets.getValue("groq"))
        server.close()
        assertEquals(ProviderErrorKind.NETWORK, error(gateway.listModels(url, key)).kind)
    }

    @Test fun `bad response shapes`() = runBlocking {
        respond(200, "not json")
        respond(200, """{"object":"list"}""")
        assertEquals(ProviderErrorKind.BAD_RESPONSE, error(gateway.listModels(baseUrl(presets.getValue("groq")), key)).kind)
        assertEquals(ProviderErrorKind.BAD_RESPONSE, error(gateway.listModels(baseUrl(presets.getValue("groq")), key)).kind)
    }
}
