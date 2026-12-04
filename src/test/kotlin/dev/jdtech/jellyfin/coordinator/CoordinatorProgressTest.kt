package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorProgressTest {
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

    private fun ping(writes: String?, progress: Boolean = true) =
        """{"name":"media-coordinator","version":"0.8.2","contract":"0.6",
        "features":["devices","events","stream"${if (progress) ",\"progress\",\"progress_compare\"" else ""}]
        ${writes?.let { ",\"progress_writes\":\"$it\"" } ?: ""}}"""

    @Test
    fun progressWritesComesFromThePing() = runBlocking {
        server.enqueue(json(ping("log")))
        server.enqueue(json(ping("on")))
        server.enqueue(json(ping(null, progress = false)))

        assertEquals(CoordinatorProgressWrites.LOG, api.progressWrites())
        // Kept until asked fresh
        assertFalse(api.writesProgress())
        assertTrue(api.writesProgress(fresh = true))
        // Without the feature, the app writes as before
        assertNull(api.progressWrites(fresh = true))
        assertEquals(3, server.requestCount)
    }

    @Test
    fun aSaveIsPutAndAnswered() = runBlocking {
        server.enqueue(
            json(
                """{"youtube_id":"TAonly0001a","position":1234.5,"duration":2400.0,
                "finished":false,"updated_at":"2026-12-02T16:03:11+00:00","device":"Pixel",
                "player":"p1","source":"app"}"""
            )
        )

        val kept =
            api.saveProgress(
                youtubeId = "TAonly0001a",
                position = 1234.5,
                duration = 2400.0,
                player = "p1",
            )

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/progress", request.url.encodedPath)
        val body = request.body?.utf8() ?: ""
        assertTrue("\"youtube_id\":\"TAonly0001a\"" in body, body)
        assertTrue("\"position\":1234.5" in body, body)
        // Left to the coordinator's rule
        assertTrue("finished" !in body && "jellyfin_id" !in body, body)
        assertEquals("Pixel", kept.device)
        assertEquals(2400.0, kept.duration)
    }

    @Test
    fun placesAreAskedCommaSeparated() = runBlocking {
        server.enqueue(
            json(
                """{"progress":[{"youtube_id":"a","position":10.0},
                {"youtube_id":"b","position":null},{"jellyfin_id":"c","position":5.0}]}"""
            )
        )

        val places = api.getProgress(youtubeIds = listOf("a", "b"), jellyfinIds = listOf("c"))

        val request = server.takeRequest()
        assertEquals("a,b", request.url.queryParameter("youtube_id"))
        assertEquals("c", request.url.queryParameter("jellyfin_id"))
        assertEquals(3, places.size)
        assertNull(places[1].position)
    }

    @Test
    fun sinceAndContinueAreRead() = runBlocking {
        server.enqueue(
            json(
                """{"items":[{"youtube_id":"a","position":10.0,"updated_at":"t1"}],
                "more":true,"next_since":"t1"}"""
            )
        )
        server.enqueue(json("""{"items":[{"youtube_id":"a","position":10.0}]}"""))

        val page = api.getProgressSince("2026-12-03T00:00:00+00:00", limit = 200)
        val started = api.getContinue(limit = 12)

        assertEquals(
            "2026-12-03T00:00:00+00:00",
            server.takeRequest().url.queryParameter("since"),
        )
        assertEquals("12", server.takeRequest().url.queryParameter("limit"))
        assertTrue(page.more)
        assertEquals("t1", page.nextSince)
        assertEquals("a", started.single().youtubeId)
    }

    @Test
    fun ownWritesAreReportedWithNullsSaid() = runBlocking {
        server.enqueue(json("""{"kept":200}"""))
        server.enqueue(json("""{"kept":1}"""))
        val writes =
            List(201) {
                CoordinatorProgressWrite(
                    target = CoordinatorWriteTarget.TUBEARCHIVIST,
                    id = "v$it",
                    at = "2026-12-03T20:00:00+00:00",
                    position = if (it == 200) null else 10.0,
                    watched = if (it == 200) true else null,
                    error = if (it == 200) "x".repeat(400) else null,
                    ok = it != 200,
                )
            }

        val kept = api.reportWrites(writes)

        assertEquals(201, kept)
        assertEquals("/api/progress/writes", server.takeRequest().url.encodedPath)
        val last = server.takeRequest().body?.utf8() ?: ""
        assertTrue("\"position\":null" in last, last)
        assertTrue("\"watched\":true" in last, last)
        assertTrue("x".repeat(300) in last && "x".repeat(301) !in last, "error cut to 300")
    }

    @Test
    fun theStreamBringsSavesAndTheSwitch() = runBlocking {
        server.enqueue(json(ping("log")))
        server.enqueue(
            stream(
                "event: ready\ndata: {\"last_id\": 4}\n\n" +
                    "event: progress\n" +
                    "data: {\"youtube_id\": \"a\", \"position\": 50.0, \"device\": \"Desktop\", \"player\": \"p2\"}\n\n" +
                    "id: 5\nevent: progress_writes_changed\n" +
                    "data: {\"id\": 5, \"type\": \"progress_writes_changed\", \"data\": {\"from\": \"log\", \"to\": \"on\"}}\n\n"
            )
        )

        assertFalse(api.writesProgress())
        val updates = withTimeout(20_000) { api.follow().take(3).toList() }

        val saved = (updates[1] as CoordinatorUpdate.Progress).progress
        assertEquals("Desktop", saved.device)
        assertEquals(50.0, saved.position)
        val change = (updates[2] as CoordinatorUpdate.Event).event.progressWritesChange
        assertEquals("on", change?.to)
        // Switched at once, without another ping
        assertTrue(api.writesProgress())
        assertEquals(2, server.requestCount)
    }
}
