package dev.jdtech.jellyfin.tubearchivist

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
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
}
