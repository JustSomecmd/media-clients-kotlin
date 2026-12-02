package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: CoordinatorApi

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.start()
        api =
            CoordinatorApi(
                object : CoordinatorConfig {
                    override val url = server.url("/").toString()
                    override val token = "mc_secret"
                }
            )
    }

    @AfterTest
    fun stop() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder()
            .code(code)
            .addHeader("Content-Type", "application/json")
            .body(body)
            .build()

    private fun stream(body: String) =
        MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body(body).build()

    private val ping =
        """{"name":"media-coordinator","version":"0.5.0","contract":"0.1",
        "features":["devices","events","stream","video_events"],
        "device":{"name":"Pixel","kind":"app","created":"2026-12-02T01:30:00+00:00"}}"""

    @Test
    fun checkSendsTheTokenAndNamesTheDevice() = runBlocking {
        server.enqueue(json(ping))

        val result = api.check(server.url("/").toString(), " mc_typed ")

        assertEquals("Pixel", result.device?.name)
        assertEquals("0.1", result.contract)
        assertTrue(api.has(CoordinatorFeature.STREAM))
        val request = server.takeRequest()
        assertEquals("/api/ping", request.url.encodedPath)
        assertEquals("Bearer mc_typed", request.headers["Authorization"])
    }

    @Test
    fun aRefusedTokenSaysSo() = runBlocking {
        server.enqueue(json("""{"error":"unknown token","code":"bad_token"}""", code = 401))

        val error =
            assertFailsWith<CoordinatorApiException> { api.check(server.url("/").toString(), "x") }

        assertEquals(401, error.code)
        assertEquals(CoordinatorApi.BAD_TOKEN, error.errorCode)
    }

    @Test
    fun anotherServiceIsNotTakenForTheCoordinator() = runBlocking {
        server.enqueue(json("""{"name":"jrwi-archiver","version":"0.15.0"}"""))

        assertFailsWith<java.io.IOException> { api.check(server.url("/").toString(), "x") }
        Unit
    }

    @Test
    fun eventsReadWithTheirVideo() = runBlocking {
        server.enqueue(
            json(
                """{"events":[{"id":7,"type":"video_downloaded","at":"2026-12-02T01:31:12+00:00",
                "data":{"youtube_id":"abc","title":"A video","channel":"A channel"}},
                {"id":8,"type":"something_new","data":{}}],"last_id":8,"gap":true}"""
            )
        )

        val page = api.getEvents(after = 6, limit = 50)

        assertEquals(listOf(7L, 8L), page.events.map { it.id })
        assertEquals(8L, page.lastId)
        assertTrue(page.gap)
        assertEquals("abc", page.events[0].video?.youtubeId)
        assertNull(page.events[1].video)
        val request = server.takeRequest()
        assertEquals("6", request.url.queryParameter("after"))
        assertEquals("50", request.url.queryParameter("limit"))
    }

    @Test
    fun followPicksUpWhereTheStreamLeftOff() = runBlocking {
        server.enqueue(
            stream(
                "retry: 3000\n\nevent: ready\ndata: {\"last_id\": 4}\n\n" +
                    "id: 5\nevent: video_found\n" +
                    "data: {\"id\": 5, \"type\": \"video_found\", \"data\": {\"youtube_id\": \"a\"}}\n\n"
            )
        )
        server.enqueue(
            stream(
                "event: ready\ndata: {\"last_id\": 6}\n\n" +
                    ": keep-alive\n\n" +
                    "id: 6\nevent: video_downloaded\n" +
                    "data: {\"id\": 6, \"type\": \"video_downloaded\", \"data\": {\"youtube_id\": \"a\"}}\n\n"
            )
        )

        val updates = withTimeout(20_000) { api.follow().take(4).toList() }

        assertEquals(CoordinatorUpdate.Ready(4, gap = false), updates[0])
        assertEquals(5L, (updates[1] as CoordinatorUpdate.Event).event.id)
        assertEquals(CoordinatorUpdate.Ready(6, gap = false), updates[2])
        assertEquals("video_downloaded", (updates[3] as CoordinatorUpdate.Event).event.type)
        val first = server.takeRequest()
        assertEquals("/api/stream", first.url.encodedPath)
        assertEquals("Bearer mc_secret", first.headers["Authorization"])
        assertNull(first.headers["Last-Event-ID"])
        assertEquals("5", server.takeRequest().headers["Last-Event-ID"])
    }

    @Test
    fun followStopsWhenTheTokenIsTakenBack() = runBlocking {
        server.enqueue(json("""{"error":"unknown token","code":"bad_token"}""", code = 401))

        val error =
            assertFailsWith<CoordinatorApiException> {
                withTimeout(20_000) { api.follow(after = 3).toList() }
            }
        assertEquals(CoordinatorApi.BAD_TOKEN, error.errorCode)
    }

    @Test
    fun retriesWaitLongerUpToAMinute() {
        assertEquals(2_000L, dev.jdtech.jellyfin.sse.sseRetryDelay(1))
        assertEquals(4_000L, dev.jdtech.jellyfin.sse.sseRetryDelay(2))
        assertEquals(60_000L, dev.jdtech.jellyfin.sse.sseRetryDelay(10))
    }

    @Test
    fun phaseOneEventsReadWithTheirData() = runBlocking {
        server.enqueue(
            json(
                """{"events":[
                {"id":10,"type":"ta_blocked","data":{"task_id":"t1","name":"download_pending",
                "label":"The download queue","date_done":"2026-12-02T08:00:00+00:00","message":"YouTube bot detection, abort!"}},
                {"id":11,"type":"channel_subscribed","data":{"channel_id":"UC1","channel":"A channel"}},
                {"id":12,"type":"jellyfin_item_added","data":{"jellyfin_id":"abc","name":"Pilot","type":"Episode",
                "series":"A show","season":1,"episode":1,"provider_ids":{"Tvdb":"123"}}}],"last_id":12}"""
            )
        )

        val events = api.getEvents(after = 9).events

        assertEquals("download_pending", events[0].taBlocked?.name)
        assertNull(events[0].channel)
        assertEquals("UC1", events[1].channel?.channelId)
        val item = events[2].jellyfinItem
        assertEquals("abc", item?.jellyfinId)
        assertEquals(1, item?.episode)
        assertEquals("123", item?.providerIds?.get("Tvdb"))
    }

    @Test
    fun freshFeaturesAskAgain() = runBlocking {
        server.enqueue(json(ping))
        server.enqueue(json(ping.replace(",\"stream\"", "")))

        assertTrue(api.has(CoordinatorFeature.STREAM))
        assertTrue(api.has(CoordinatorFeature.STREAM))
        assertEquals(false, api.has(CoordinatorFeature.STREAM, fresh = true))
        assertEquals(2, server.requestCount)
    }
}
