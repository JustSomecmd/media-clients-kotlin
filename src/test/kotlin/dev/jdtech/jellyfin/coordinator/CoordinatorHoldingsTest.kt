package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorHoldingsTest {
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

    private fun json(body: String) =
        MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    @Test
    fun holdingsAreSentWhole() = runBlocking {
        server.enqueue(
            json(
                """{"jrwi":[{"item_id":300,"post_id":298,"kind":"audio"}],"youtube_ids":["abc"],
                "jellyfin_ids":[],"updated":"2026-12-17T10:00:00+00:00"}"""
            )
        )

        val kept =
            api.putHoldings(
                CoordinatorHoldings(
                    jrwi = listOf(CoordinatorJrwiHolding(300, 298, CoordinatorJrwiHolding.AUDIO)),
                    youtubeIds = listOf("abc"),
                )
            )

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/holdings", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body?.utf8() ?: "").jsonObject
        val jrwi = body["jrwi"]!!.jsonArray[0].jsonObject
        assertEquals("300", jrwi["item_id"]!!.jsonPrimitive.content)
        assertEquals("audio", jrwi["kind"]!!.jsonPrimitive.content)
        assertEquals("2026-12-17T10:00:00+00:00", kept.updated)
        assertEquals(listOf("abc"), kept.youtubeIds)
    }

    @Test
    fun othersAreAskedInOneRequest() = runBlocking {
        server.enqueue(
            json(
                """{"holdings":[{"for":{"youtube_id":"abc"},"devices":[]},
                {"for":{"jrwi_item":300},"devices":[{"device":"Desktop","kinds":["audio","video"],
                "updated":"2026-12-17T09:58:00+00:00"}]}]}"""
            )
        )

        val others = api.getHeldElsewhere(youtubeIds = listOf("abc"), jrwiItems = listOf(300))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/holdings/others", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.body?.utf8() ?: "").jsonObject
        assertEquals("300", body["jrwi_items"]!!.jsonArray[0].jsonPrimitive.content)
        assertEquals("abc", others[0].target.youtubeId)
        assertTrue(others[0].devices.isEmpty())
        assertEquals(300L, others[1].target.jrwiItem)
        assertEquals("Desktop", others[1].devices[0].device)
        assertEquals(listOf("audio", "video"), others[1].devices[0].kinds)
    }

    @Test
    fun nothingAskedSendsNothing() = runBlocking {
        assertTrue(api.getHeldElsewhere().isEmpty())
        assertEquals(0, server.requestCount)
    }

    @Test
    fun heldEventsAreRead() {
        val handOver =
            CoordinatorEvent(
                1,
                CoordinatorEventType.HELD_VIDEO_HANDED_OVER,
                data =
                    Json.parseToJsonElement(
                            """{"item_id":300,"post_id":300,"youtube_id":"abc","title":"T","archiver_event":4521}"""
                        )
                        .jsonObject,
            )
        val transcripts =
            CoordinatorEvent(
                2,
                CoordinatorEventType.HELD_TRANSCRIPT_CHANGED,
                data =
                    Json.parseToJsonElement(
                            """{"item_ids":[300,301],"items":[{"item_id":300,"why":"timed","aligned":true},
                            {"item_id":301,"why":"read"}]}"""
                        )
                        .jsonObject,
            )

        assertEquals("abc", handOver.heldHandOver?.youtubeId)
        assertEquals(300L, handOver.heldHandOver?.itemId)
        assertNull(handOver.heldTranscripts)
        assertEquals(listOf(300L, 301L), transcripts.heldTranscripts?.itemIds)
        assertNull(transcripts.heldTranscripts?.items?.get(1)?.aligned)
    }
}
