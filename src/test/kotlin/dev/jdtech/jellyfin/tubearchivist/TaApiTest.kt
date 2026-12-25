package dev.jdtech.jellyfin.tubearchivist

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class TaApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TaApi

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.start()
        api =
            TaApi(
                object : TaConfig {
                    override val url = server.url("/").toString()
                    override val token = "secret"
                }
            )
    }

    @AfterTest
    fun stop() {
        server.close()
    }

    @Test
    fun getVideosSendsTheTokenAndFilters() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"data":[{"youtube_id":"abc","title":"A video"}],
                    "paginate":{"current_page":1,"last_page":3,"total_hits":51}}"""
                )
                .build()
        )

        val page = api.getVideos(playlist = "PL1", watch = "unwatched")

        assertEquals(listOf("abc"), page.data.map { it.youtubeId })
        assertTrue(page.hasMore)
        assertEquals(51, page.paginate?.totalHits)
        val request = server.takeRequest()
        assertEquals("Token secret", request.headers["Authorization"])
        assertEquals("/api/video/", request.url.encodedPath)
        assertEquals("PL1", request.url.queryParameter("playlist"))
        assertEquals("unwatched", request.url.queryParameter("watch"))
    }

    @Test
    fun anEmptyListReadsAsAnEmptyPage() = runTest {
        server.enqueue(MockResponse.Builder().body("[]").build())

        val page = api.getVideos()

        assertTrue(page.data.isEmpty())
        assertFalse(page.hasMore)
    }

    private fun answer(code: Int, body: String = "{}") =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun ignoringAsksTheWayTubeArchivist061Does() = runTest {
        answer(200)

        api.ignoreVideo("video000001")

        val request = server.takeRequest()
        assertEquals("/api/download/video000001/", request.url.encodedPath)
        assertEquals("""{"status":"ignore-force"}""", request.body?.utf8())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun ignoringOnANewerTubeArchivistGoesWithDeleting() = runTest {
        answer(400)
        // Deleted before, and put on the ignore list all the same
        answer(404)

        api.ignoreVideo("video000001")

        server.takeRequest()
        val request = server.takeRequest()
        assertEquals("DELETE", request.method)
        assertEquals("/api/video/video000001/", request.url.encodedPath)
        assertEquals("true", request.url.queryParameter("ignore"))
    }

    // In real time, as the server answers in it
    @Test
    fun waitsUntilTheVideoIsOnTheIgnoreList() = runBlocking {
        answer(404)
        answer(200, """{"youtube_id":"video000001","status":"ignore"}""")

        assertEquals(
            emptySet(),
            api.waitUntilIgnored(listOf("video000001"), every = 1.milliseconds),
        )
        assertEquals(2, server.requestCount)
    }

    @Test
    fun aVideoPutBackInTheQueueIsMovedToTheIgnoreList() = runBlocking {
        answer(200, """{"youtube_id":"video000001","status":"pending"}""")
        answer(200)

        assertEquals(
            emptySet(),
            api.waitUntilIgnored(listOf("video000001"), every = 1.milliseconds),
        )
        server.takeRequest()
        assertEquals("""{"status":"ignore"}""", server.takeRequest().body?.utf8())
    }

    @Test
    fun givesTheVideosThatNeverGetOnTheIgnoreList() = runBlocking {
        repeat(100) { answer(404) }

        val left =
            api.waitUntilIgnored(
                listOf("video000001"),
                timeout = 300.milliseconds,
                every = 20.milliseconds,
            )
        assertEquals(setOf("video000001"), left)
    }
}
