package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorSegmentsTest {
    private lateinit var server: MockWebServer
    private lateinit var api: CoordinatorApi

    private val segment = CoordinatorSegment("s1", start = 252.0, end = 311.5, category = "sponsor")
    private val answer =
        """{"id":"s1","start":252.0,"end":311.5,"category":"sponsor","device":"Pixel",
        "changed":"2026-12-29T16:30:00+00:00"}"""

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

    private fun answers(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun ofOneVideo() = runBlocking {
        answers("""{"youtube_id":"abc","segments":[$answer]}""")
        answers("""{"youtube_id":"abc","segments":[]}""")

        val found = api.getSegments("abc").single()
        assertEquals(segment, found.copy(device = null, changed = null))
        assertEquals("Pixel", found.device)
        assertEquals(emptyList(), api.getSegments("abc"))
        assertEquals("/api/segments/abc", server.takeRequest().url.encodedPath)
    }

    @Test
    fun ofManyVideos() = runBlocking {
        answers("""{"videos":[{"youtube_id":"v1","segments":[$answer]}]}""")
        answers("""{"videos":[{"youtube_id":"v101","segments":[]}]}""")

        assertEquals(setOf("v1"), api.getSegments((1..101).map { "v$it" }).keys)
        server.takeRequest()
        assertEquals("v101", server.takeRequest().url.queryParameter("youtube_ids"))
    }

    @Test
    fun savedAndTakenAway() = runBlocking {
        answers(answer)
        answers("""{"deleted":true}""")

        assertEquals("Pixel", api.saveSegment("abc", segment).device)
        api.deleteSegment("abc", "s1")

        val saved = server.takeRequest()
        assertEquals("PUT", saved.method)
        assertEquals("/api/segments/abc/s1", saved.url.encodedPath)
        assertEquals("""{"start":252.0,"end":311.5,"category":"sponsor"}""", saved.body?.utf8())
        val deleted = server.takeRequest()
        assertEquals("DELETE", deleted.method)
        assertEquals("/api/segments/abc/s1", deleted.url.encodedPath)
    }

    @Test
    fun oneThatsGoneIsTakenAway() = runBlocking {
        answers("""{"error":"No such segment","code":"not_found"}""", code = 404)
        answers("""{"error":"Busy","code":"server_error"}""", code = 500)

        api.deleteSegment("abc", "s1")
        assertFailsWith<CoordinatorApiException> { api.deleteSegment("abc", "s1") }
        Unit
    }

    @Test
    fun event() {
        fun read(type: String) =
            api.json
                .decodeFromString(
                    CoordinatorEvent.serializer(),
                    """{"id":5,"type":"$type","data":{"youtube_id":"abc","device":"Pixel"}}""",
                )
                .segmentsChange

        assertEquals(CoordinatorSegmentsChange("abc", "Pixel"), read("segments_changed"))
        assertNull(read("seen_changed"))
    }
}
