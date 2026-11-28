// SPDX-License-Identifier: GPL-3.0-only
package com.shivansh.voiceboard.gif

import com.shivansh.voiceboard.ai.ProviderErrorKind
import com.shivansh.voiceboard.ai.ProviderException
import com.shivansh.voiceboard.net.Http
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GiphyApiTest {
    private lateinit var server: MockWebServer
    private val key = "giphyKEY1234567890"

    private val sample = """
        {"data":[
          {"type":"gif","id":"abc123","url":"https://giphy.com/gifs/abc123","title":"Happy Dance GIF",
           "images":{
             "fixed_width":{"url":"https://media.giphy.com/fw.gif","width":"200","height":"150","webp":"https://media.giphy.com/fw.webp"},
             "fixed_width_downsampled":{"url":"https://media.giphy.com/fwd.gif","width":"200","height":"150"},
             "downsized":{"url":"https://media.giphy.com/ds.gif","width":"480","height":"360"},
             "original":{"url":"https://media.giphy.com/orig.gif"}}},
          {"type":"gif","id":"noimages","title":"broken"},
          {"type":"gif","id":"onlyfixed","url":"https://giphy.com/gifs/onlyfixed","title":"",
           "images":{"fixed_width":{"url":"https://media.giphy.com/o.gif","width":"200","height":"300"}}}
        ],
        "pagination":{"total_count":30,"count":24,"offset":0},
        "meta":{"status":200,"msg":"OK"}}
    """.trimIndent()

    @BeforeTest fun setUp() { server = MockWebServer(); server.start() }
    @AfterTest fun tearDown() { server.close() }

    @Test fun `parses gifs and picks renditions`() {
        val page = GiphyApi.parse(sample, offset = 0, animatedWebp = true)
        assertEquals(listOf("abc123", "onlyfixed"), page.gifs.map { it.id }) // order kept, broken entry skipped
        val g = page.gifs[0]
        assertEquals("https://media.giphy.com/fw.webp", g.previewUrl)
        assertEquals("https://media.giphy.com/ds.gif", g.sendUrl)
        assertEquals("https://giphy.com/gifs/abc123", g.pageUrl)
        assertEquals(200 to 150, g.previewWidth to g.previewHeight)
        assertEquals("GIF", page.gifs[1].title) // empty title gets a fallback
        assertEquals("https://media.giphy.com/o.gif", page.gifs[1].sendUrl)
        assertEquals(24, page.nextOffset)
    }

    @Test fun `older androids get gif previews instead of animated webp`() {
        assertEquals("https://media.giphy.com/fwd.gif", GiphyApi.parse(sample, 0, animatedWebp = false).gifs[0].previewUrl)
    }

    @Test fun `last page has no next offset`() {
        assertNull(GiphyApi.parse(sample.replace("\"count\":24,\"offset\":0", "\"count\":6,\"offset\":24"), offset = 24, animatedWebp = true).nextOffset)
        assertNull(GiphyApi.parse("""{"data":[],"pagination":{"total_count":0,"count":0,"offset":0}}""", 0, true).nextOffset)
    }

    @Test fun `trending and search requests`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(200).body(sample).build())
        server.enqueue(MockResponse.Builder().code(200).body(sample).build())
        val api = GiphyApi(Http.client, server.url("/v1/gifs").toString())
        api.trending(key, 0, "pg-13")
        api.search(key, "happy birthday", 24, "g")
        val trending = server.takeRequest().url
        assertEquals("/v1/gifs/trending", trending.encodedPath)
        assertEquals(key, trending.queryParameter("api_key"))
        assertEquals("pg-13", trending.queryParameter("rating"))
        assertEquals("24", trending.queryParameter("limit"))
        assertNull(trending.queryParameter("q"))
        val search = server.takeRequest().url
        assertEquals("/v1/gifs/search", search.encodedPath)
        assertEquals("happy birthday", search.queryParameter("q"))
        assertEquals("24", search.queryParameter("offset"))
        assertEquals("g", search.queryParameter("rating"))
        // no tracking: no random_id / user id / pingback parameters
        assertFalse(search.queryParameterNames.any { it.contains("random") || it.contains("user") || it.contains("pingback") })
    }

    @Test fun `bad key`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(401).body("""{"data":[],"meta":{"status":401,"msg":"Unauthorized"}}""").build())
        val api = GiphyApi(Http.client, server.url("/v1/gifs").toString())
        val e = assertFailsWith<ProviderException> { api.trending(key, 0, "pg-13") }
        assertEquals(ProviderErrorKind.INVALID_KEY, e.kind)
        assertTrue(e.detail.orEmpty().isNotEmpty())
    }
}
