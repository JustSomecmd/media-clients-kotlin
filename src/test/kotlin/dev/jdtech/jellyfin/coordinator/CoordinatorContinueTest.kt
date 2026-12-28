package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorContinueTest {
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
    fun offTheListAndBack() = runBlocking {
        server.enqueue(MockResponse.Builder().body("""{"changed":1}""").build())
        server.enqueue(MockResponse.Builder().body("""{"changed":0}""").build())

        assertEquals(1, api.removeFromContinue(listOf("abc", "abc")))
        assertEquals(0, api.restoreToContinue(listOf("abc")))

        val removed = server.takeRequest()
        assertEquals("POST", removed.method)
        assertEquals("/api/continue/remove", removed.url.encodedPath)
        assertEquals("""{"youtube_ids":["abc"]}""", removed.body?.utf8())
        assertEquals("/api/continue/restore", server.takeRequest().url.encodedPath)
    }

    @Test
    fun manyGoInParts() = runBlocking {
        repeat(2) { server.enqueue(MockResponse.Builder().body("""{"changed":3}""").build()) }

        assertEquals(6, api.removeFromContinue((1..501).map { "v$it" }))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun event() {
        fun read(type: String) =
            api.json
                .decodeFromString(
                    CoordinatorEvent.serializer(),
                    """{"id":5,"type":"$type","data":{"youtube_ids":["abc"],"removed":false,
                    "device":"Pixel"}}""",
                )
                .continueChange

        val change = read("continue_changed")
        assertEquals(listOf("abc"), change?.youtubeIds)
        assertFalse(change!!.removed)
        assertEquals("Pixel", change.device)
        assertNull(read("seen_changed"))
    }
}
