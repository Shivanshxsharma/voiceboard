// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.net

import com.shivansh.voiceboard.ai.AllProvidersFailedException
import com.shivansh.voiceboard.ai.CleanupPrompt
import com.shivansh.voiceboard.ai.DictationPrefs
import com.shivansh.voiceboard.ai.FallbackChain
import com.shivansh.voiceboard.ai.ProviderConfig
import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.ai.ProviderPreset
import com.shivansh.voiceboard.ai.ProviderPresets
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okio.ByteString.Companion.decodeBase64
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Request/response shapes for every shipped preset, against a local mock server. */
class ProviderClientsTest {
    private lateinit var server: MockWebServer
    private val presets = ProviderPresets.parse(File("src/standard/assets/providers.json").readText()).associateBy { it.id }
    private val factory = HttpProviderFactory(Http.client)
    private val key = "test-key-1234567890"
    private val audio = ByteArray(3200) { (it % 251).toByte() } // stand-in for a WAV file

    @BeforeTest fun setUp() { server = MockWebServer(); server.start() }
    @AfterTest fun tearDown() { server.close() }

    /** Points a preset at the mock server, keeping its real path. The custom preset gets /v1. */
    private fun config(preset: ProviderPreset, sttModel: String? = null, llmModel: String? = null) = ProviderConfig(
        enabled = true,
        baseUrl = server.url(if (preset.custom) "/v1" else java.net.URI(preset.baseUrl).path).toString(),
        sttModel = sttModel,
        llmModel = llmModel,
    )

    private fun respond(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).build())
    private fun chatAnswer(content: String) =
        """{"id":"x","choices":[{"index":0,"message":{"role":"assistant","content":${JsonPrimitive(content)}},"finish_reason":"stop"}]}"""
    private fun RecordedRequest.text() = body!!.utf8()
    private fun RecordedRequest.json() = Json.parseToJsonElement(text()).jsonObject

    // ---------------- speech-to-text

    @Test fun `groq transcription is multipart with model, language and vocabulary in the prompt`() = runBlocking {
        val groq = presets.getValue("groq")
        respond("""{"text":" I'll reach at 6 pm. ","x_groq":{"id":"req_1"}}""")
        val stt = factory.stt(groq, config(groq), key)!!
        val text = stt.transcribe(audio, "audio/wav", "en", "Earlier text.", listOf("NSUT", "DEBSOC")).getOrThrow()
        assertEquals("I'll reach at 6 pm.", text)
        val r = server.takeRequest()
        assertEquals("/openai/v1/audio/transcriptions", r.url.encodedPath)
        assertEquals("Bearer $key", r.headers["Authorization"])
        assertTrue(r.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        val body = r.text()
        assertTrue("name=\"file\"; filename=\"audio.wav\"" in body)
        assertTrue("whisper-large-v3-turbo" in body)
        assertTrue("name=\"language\"" in body)
        assertTrue("Earlier text. NSUT, DEBSOC" in body)
        assertFalse("context_bias" in body)
    }

    @Test fun `mistral sends vocabulary as repeated context_bias fields and no prompt`() = runBlocking {
        val mistral = presets.getValue("mistral")
        respond("""{"model":"voxtral-mini-transcribe-3","text":"Meet at NSUT","language":"en"}""")
        val stt = factory.stt(mistral, config(mistral), key)!!
        assertEquals("Meet at NSUT", stt.transcribe(audio, "audio/wav", null, "ignored sample", listOf("NSUT", "Alder Creek Design", "NSUT")).getOrThrow())
        val r = server.takeRequest()
        assertEquals("/v1/audio/transcriptions", r.url.encodedPath)
        val body = r.text()
        assertEquals(2, Regex("name=\"context_bias\"").findAll(body).count()) // duplicates dropped
        assertTrue("Alder Creek Design" in body)
        assertTrue("voxtral-mini-transcribe-3" in body)
        assertFalse("name=\"prompt\"" in body)
        assertFalse("name=\"language\"" in body)
    }

    @Test fun `custom provider accepts a plain text transcription body`() = runBlocking {
        val custom = presets.getValue("custom")
        respond("hello from a plain server\n")
        val stt = factory.stt(custom, config(custom, sttModel = "whisper-1"), key)!!
        assertEquals("hello from a plain server", stt.transcribe(audio, "audio/wav", null, null).getOrThrow())
        assertEquals("/v1/audio/transcriptions", server.takeRequest().url.encodedPath)
    }

    @Test fun `custom provider without models builds nothing`() {
        val custom = presets.getValue("custom")
        assertNull(factory.stt(custom, config(custom), key)) // no speech model typed yet
        assertNull(config(custom).llmModel(custom))          // so VoiceEngine never picks it for cleanup either
    }

    @Test fun `gemini transcribes audio sent as input_audio in a chat request`() = runBlocking {
        val gemini = presets.getValue("gemini")
        respond(chatAnswer("Yaar kal meeting hai na toh I'll be late"))
        val stt = factory.stt(gemini, config(gemini), key)!!
        assertTrue(stt.takesInstructions)
        val text = stt.transcribe(audio, "audio/wav", null, "Write Hindi words in Roman (Latin) letters.", listOf("NSUT")).getOrThrow()
        assertEquals("Yaar kal meeting hai na toh I'll be late", text)
        val r = server.takeRequest()
        assertEquals("/v1beta/openai/chat/completions", r.url.encodedPath)
        val body = r.json()
        assertEquals("gemini-3.5-flash-lite", body["model"]!!.jsonPrimitive.content)
        assertEquals("minimal", body["reasoning_effort"]!!.jsonPrimitive.content)
        val parts = body["messages"]!!.jsonArray.single().jsonObject["content"]!!.jsonArray
        val instruction = parts[0].jsonObject["text"]!!.jsonPrimitive.content
        assertTrue(instruction.startsWith("Transcribe exactly, in the original language and script."))
        assertTrue("Roman (Latin) letters" in instruction)
        assertTrue("Spell these names and terms exactly: NSUT." in instruction)
        val inputAudio = parts[1].jsonObject["input_audio"]!!.jsonObject
        assertEquals("input_audio", parts[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("wav", inputAudio["format"]!!.jsonPrimitive.content)
        assertContentEquals(audio, inputAudio["data"]!!.jsonPrimitive.content.decodeBase64()!!.toByteArray())
    }

    @Test fun `gemini single pass returns raw and clean text`() = runBlocking {
        val gemini = presets.getValue("gemini")
        respond(chatAnswer("RAW: um so like I'll reach at 5, no wait, 6 pm\nCLEAN: I'll reach at 6 pm."))
        val single = factory.singlePass(gemini, config(gemini), key)!!
        val system = CleanupPrompt.build(DictationPrefs(), "WhatsApp")
        val result = single.transcribeAndClean(audio, "audio/wav", system, null).getOrThrow()
        assertEquals("um so like I'll reach at 5, no wait, 6 pm", result.raw)
        assertEquals("I'll reach at 6 pm.", result.clean)
        val messages = server.takeRequest().json()["messages"]!!.jsonArray
        assertEquals("system", messages[0].jsonObject["role"]!!.jsonPrimitive.content)
        assertTrue("Target app: WhatsApp." in messages[0].jsonObject["content"]!!.jsonPrimitive.content)
        assertTrue((messages[1].jsonObject["content"] as JsonArray).size == 2)
        assertNull(factory.singlePass(presets.getValue("groq"), config(presets.getValue("groq")), key))
    }

    // ---------------- cleanup (every preset with an LLM)

    @Test fun `cleanup request shape for every preset`() = runBlocking {
        val expectedExtras = mapOf(
            "groq" to emptySet(),
            "gemini" to setOf("reasoning_effort"),
            "mistral" to emptySet(),
            "zai" to setOf("thinking"),
            "nvidia" to setOf("chat_template_kwargs"),
            "custom" to emptySet(),
        )
        val expectedPath = mapOf(
            "groq" to "/openai/v1/chat/completions",
            "gemini" to "/v1beta/openai/chat/completions",
            "mistral" to "/v1/chat/completions",
            "zai" to "/api/paas/v4/chat/completions",
            "nvidia" to "/v1/chat/completions",
            "custom" to "/v1/chat/completions",
        )
        for ((id, extras) in expectedExtras) {
            val preset = presets.getValue(id)
            val cfg = config(preset, llmModel = if (preset.custom) "deepseek-chat" else null)
            val model = cfg.llmModel(preset)!!
            respond(chatAnswer("<think>hmm</think>I'll reach at 6 pm."))
            val llm = factory.llm(preset, cfg, key)!!
            assertEquals("I'll reach at 6 pm.", com.shivansh.voiceboard.ai.ModelOutput.clean(llm.complete("SYSTEM", "um so like 5 no 6", model).getOrThrow()))
            val r = server.takeRequest()
            assertEquals(expectedPath[id], r.url.encodedPath, id)
            val body = r.json()
            assertEquals(model, body["model"]!!.jsonPrimitive.content, id)
            assertEquals("1024", body["max_tokens"]!!.jsonPrimitive.content, id)
            val messages = body["messages"]!!.jsonArray
            assertEquals(listOf("system", "user"), messages.map { it.jsonObject["role"]!!.jsonPrimitive.content }, id)
            assertEquals("um so like 5 no 6", messages[1].jsonObject["content"]!!.jsonPrimitive.content, id)
            assertEquals(extras, body.keys - setOf("model", "messages", "max_tokens", "stream"), id)
        }
        assertEquals("disabled", (presets.getValue("zai").llm!!.requestExtras!!["thinking"] as JsonObject)["type"]!!.jsonPrimitive.content)
    }

    @Test fun `an unsupported extra is dropped after a 400 and the request retried once`() = runBlocking {
        val nvidia = presets.getValue("nvidia")
        respond("""{"error":{"message":"Unknown field chat_template_kwargs"}}""", code = 400)
        respond(chatAnswer("Fine."))
        val llm = factory.llm(nvidia, config(nvidia), key)!!
        assertEquals("Fine.", llm.complete("s", "u", "m").getOrThrow())
        assertTrue("chat_template_kwargs" in server.takeRequest().json())
        assertFalse("chat_template_kwargs" in server.takeRequest().json())
    }

    @Test fun `a bad key is not retried, even with extras`() = runBlocking {
        val zai = presets.getValue("zai")
        respond("""{"error":{"code":"1000","message":"Authentication failed"}}""", code = 401)
        val e = factory.llm(zai, config(zai), key)!!.complete("s", "u", "glm-4.7-flash").exceptionOrNull()
        assertEquals(ProviderErrorKind.INVALID_KEY, (e as ProviderException).kind)
        assertEquals(1, server.requestCount)
    }

    @Test fun `array content parts are joined`() = runBlocking {
        val mistral = presets.getValue("mistral")
        respond("""{"choices":[{"message":{"role":"assistant","content":[{"type":"text","text":"Hello "},{"type":"text","text":"there."}]}}]}""")
        assertEquals("Hello there.", factory.llm(mistral, config(mistral), key)!!.complete("s", "u", "m").getOrThrow())
    }

    // ---------------- fallback across real clients

    @Test fun `bad primary key falls back to the next provider`() = runBlocking {
        val groq = presets.getValue("groq")
        val mistral = presets.getValue("mistral")
        respond("""{"error":{"message":"Invalid API Key"}}""", code = 401)  // groq
        respond("""{"text":"I'll reach at 6 pm."}""")                       // mistral
        val chain = listOf(factory.stt(groq, config(groq), key)!!, factory.stt(mistral, config(mistral), key)!!)
        val result = FallbackChain.run(chain, { it.id }) { it.transcribe(audio, "audio/wav", null, null) }.getOrThrow()
        assertEquals("mistral", result.providerId)
        assertEquals("groq", result.failed.single().providerId)
        assertEquals(ProviderErrorKind.INVALID_KEY, (result.failed.single().error as ProviderException).kind)
    }

    @Test fun `every provider failing gives the primary error`() = runBlocking {
        val groq = presets.getValue("groq")
        val gemini = presets.getValue("gemini")
        respond("""{"error":{"message":"slow down"}}""", code = 429)
        respond("""{"error":{"message":"overloaded"}}""", code = 503)
        val chain = listOf(factory.stt(groq, config(groq), key)!!, factory.stt(gemini, config(gemini), key)!!)
        val e = FallbackChain.run(chain, { it.id }) { it.transcribe(audio, "audio/wav", null, null) }.exceptionOrNull()
        assertIs<AllProvidersFailedException>(e)
        assertEquals(ProviderErrorKind.RATE_LIMITED, (e.primaryError as ProviderException).kind)
        assertEquals(ProviderErrorKind.SERVER, (e.attempts[1].error as ProviderException).kind)
    }
}
