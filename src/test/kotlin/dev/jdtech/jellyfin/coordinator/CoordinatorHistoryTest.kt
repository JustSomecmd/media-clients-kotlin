package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorHistoryTest {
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
    fun history() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"date":"2026-12-20","items":[
                    {"kind":"youtube","youtube_id":"abc","first_played":"2026-12-20T09:12:30+00:00",
                     "last_played":"2026-12-20T09:40:02+00:00","device":"Pixel"},
                    {"kind":"jrwi","jrwi_item":300,"first_played":"2026-12-20T10:00:00+00:00",
                     "last_played":"2026-12-20T11:00:00+00:00","device":"Desktop"},
                    {"kind":"jellyfin","jellyfin_id":"8f2c","first_played":"2026-12-20T12:00:00+00:00"}],
                    "days":["2026-12-20","2026-12-19"]}"""
                )
                .build()
        )

        val history = api.getHistory("2026-12-20")
        val request = server.takeRequest()
        assertEquals("/api/history", request.url.encodedPath)
        assertEquals("2026-12-20", request.url.queryParameter("date"))
        assertEquals(3, history.items.size)
        assertEquals("abc", history.items[0].youtubeId)
        assertEquals(300L, history.items[1].jrwiItem)
        assertEquals("8f2c", history.items[2].jellyfinId)
        assertNull(history.items[2].lastPlayed)
        assertEquals(listOf("2026-12-20", "2026-12-19"), history.days)
    }
}
