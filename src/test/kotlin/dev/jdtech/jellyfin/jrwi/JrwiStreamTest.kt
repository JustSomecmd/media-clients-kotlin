package dev.jdtech.jellyfin.jrwi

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
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class JrwiStreamTest {
    private lateinit var server: MockWebServer
    private lateinit var api: JrwiApi

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.start()
        api =
            JrwiApi(
                object : JrwiConfig {
                    override val url = server.url("/").toString()
                    override val token = "secret"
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

    private fun ping(vararg features: String) =
        json(
            """{"name":"jrwi-archiver","version":"0.16.0","contract":"0.34","features":[${
                features.joinToString(",") { "\"$it\"" }
            }]}"""
        )

    @Test
    fun followReadsEventsProgressAndStatusAndPicksUpAfterTheLastEvent() = runBlocking {
        server.enqueue(ping("stream", "event_ids"))
        server.enqueue(
            stream(
                "event: ready\ndata: {\"last_id\": 1412}\n\n" +
                    "id: 1413\nevent: job_claimed\n" +
                    "data: {\"id\": 1413, \"type\": \"job_claimed\", \"at\": \"2026-12-02T09:00:00+00:00\"," +
                    " \"post_id\": 300, \"data\": {\"item_id\": 300, \"by\": \"LAPTOP\", \"until\": \"x\"}}\n\n" +
                    "event: progress\n" +
                    "data: {\"item_id\": 300, \"post_id\": 298, \"position\": 1234.5, \"finished\": false," +
                    " \"device\": \"Pixel\", \"player\": \"p1\"}\n\n" +
                    ": keep-alive\n\n" +
                    "event: status\ndata: {\"running\": true, \"phase\": \"Reading the feed\"}\n\n"
            )
        )
        server.enqueue(
            stream(
                "event: ready\ndata: {\"last_id\": 1414}\n\n" +
                    "id: 1414\nevent: files_changed\n" +
                    "data: {\"id\": 1414, \"type\": \"files_changed\", \"at\": \"2026-12-02T09:01:00+00:00\"," +
                    " \"data\": {\"all\": false, \"count\": 1, \"paths\":" +
                    " [{\"path\": \"Riptide/Season 01/x.mp4\", \"change\": \"created\"}]}}\n\n"
            )
        )

        val updates = withTimeout(20_000) { api.follow().take(6).toList() }

        assertEquals(JrwiUpdate.Ready(1412), updates[0])
        val claimed = (updates[1] as JrwiUpdate.Event).event
        assertEquals(1413L, claimed.id)
        assertEquals("LAPTOP", claimed.job?.by)
        val saved = (updates[2] as JrwiUpdate.Progress).saved
        assertEquals(300L, saved.itemId)
        assertEquals("p1", saved.progress.player)
        assertTrue((updates[3] as JrwiUpdate.Status).status.running)
        assertEquals(JrwiUpdate.Ready(1414), updates[4])
        val changed = (updates[5] as JrwiUpdate.Event).event.filesChanged
        assertEquals("created", changed?.paths?.single()?.change)

        assertEquals("/api/ping", server.takeRequest().url.encodedPath)
        val first = server.takeRequest()
        assertEquals("/api/stream", first.url.encodedPath)
        assertEquals("Token secret", first.headers["Authorization"])
        assertNull(first.headers["Last-Event-ID"])
        assertEquals("1413", server.takeRequest().headers["Last-Event-ID"])
    }

    @Test
    fun followStopsWhenTheTokenIsRefused() = runBlocking {
        server.enqueue(ping("stream"))
        server.enqueue(json("""{"error":"Invalid API token"}""", code = 401))

        val error =
            assertFailsWith<JrwiApiException> { withTimeout(20_000) { api.follow().toList() } }
        assertEquals(401, error.code)
    }

    @Test
    fun withoutTheStreamItAsksForEventsAfterTheLastOne() = runTest {
        server.enqueue(ping("event_ids"))
        server.enqueue(json("""[{"id":20,"type":"new_item","at":"2026-12-02T09:00:00+00:00"}]"""))
        server.enqueue(
            json(
                """[{"id":22,"type":"check_failed","at":"2026-12-02T09:02:00+00:00"},
                {"id":21,"type":"new_item","at":"2026-12-02T09:01:00+00:00"}]"""
            )
        )

        val updates = api.follow(after = 19).take(4).toList()

        assertEquals(JrwiUpdate.Polling, updates[0])
        assertEquals(
            listOf(20L, 21L, 22L),
            updates.drop(1).map { (it as JrwiUpdate.Event).event.id },
        )
        server.takeRequest()
        assertEquals("19", server.takeRequest().url.queryParameter("after"))
        assertEquals("20", server.takeRequest().url.queryParameter("after"))
    }

    @Test
    fun transcriptChangesRead() {
        val event =
            JrwiEvent(
                id = 5,
                type = JrwiEventType.TRANSCRIPT_CHANGED,
                at = "x",
                data =
                    kotlinx.serialization.json.Json.parseToJsonElement(
                        """{"item_id": 300, "why": "timed", "aligned": true}"""
                    ) as kotlinx.serialization.json.JsonObject,
            )
        assertEquals(300L, event.transcriptChange?.itemId)
        assertNull(event.job)
    }
}
