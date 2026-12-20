package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorSeenTest {
    private lateinit var server: MockWebServer
    private lateinit var api: CoordinatorApi

    @BeforeTest
    fun setUp() {
        server = MockWebServer()
        server.start()
        api =
            CoordinatorApi(
                object : CoordinatorConfig {
                    override val url = server.url("/").toString()
                    override val token = "mc_token"
                }
            )
    }

    @AfterTest
    fun tearDown() {
        server.close()
    }

    @Test
    fun markSeen() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"new":1}""").build())
        assertEquals(1, api.markSeen(listOf("abc", "abc")))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/seen", request.url.encodedPath)
        assertEquals("""{"youtube_ids":["abc"]}""", request.body?.utf8())
    }

    @Test
    fun markUnseen() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"changed":2}""").build())
        assertEquals(2, api.markUnseen(listOf("a", "b")))
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/seen/unseen", request.url.encodedPath)
        assertEquals("""{"youtube_ids":["a","b"]}""", request.body?.utf8())
    }

    @Test
    fun channels() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"since":"2026-12-20T15:00:00+00:00","indexed":null,"unseen":4,
                    "channels":[{"channel_id":"UCa","unseen":3},{"channel_id":"UCb","unseen":1}]}"""
                )
                .build()
        )
        val seen = api.getSeenChannels()
        assertEquals("/api/seen/channels", server.takeRequest().url.encodedPath)
        assertEquals(4, seen.unseen)
        assertEquals("UCa", seen.channels[0].channelId)
        assertEquals(1, seen.channels[1].unseen)
    }

    @Test
    fun which() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"seen":["a"],"unseen":["b"]}""").build())
        val seen = api.getSeen(listOf("a", "b"))
        assertEquals("a,b", server.takeRequest().url.queryParameter("youtube_ids"))
        assertEquals(listOf("a"), seen.seen)
        assertEquals(listOf("b"), seen.unseen)
    }

    @Test
    fun event() {
        val event =
            api.json.decodeFromString(
                CoordinatorEvent.serializer(),
                """{"id":5,"type":"seen_changed","data":{"youtube_ids":[],"device":null,
                "channels":[{"channel_id":"UCa","unseen":0}]}}""",
            )
        val change = event.seenChange!!
        assertTrue(change.youtubeIds.isEmpty())
        assertEquals(0, change.channels.single().unseen)
    }
}
