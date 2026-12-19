package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorChannelSizesTest {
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
    fun channelSizesAreRead() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/json")
                .body(
                    """{"channels":[{"channel_id":"UC1","name":"One","media_size":2800000000,
                    "videos":4,"duration":2400.0,"subscribers":251000,"channel":{"channel_id":"UC1","channel_name":"One",
                    "channel_subscribed":true}},{"channel_id":"UC2","name":"Two","media_size":0,
                    "videos":0,"duration":0,"channel":null}],"total":{"media_size":2800000000,
                    "videos":4,"duration":2400.0},"indexed":"2026-12-18T10:00:00+00:00"}"""
                )
                .build()
        )

        val sizes = api.getChannelSizes(sort = "size", order = "desc")

        val request = server.takeRequest()
        assertEquals("/api/channels/sizes", request.url.encodedPath)
        assertEquals("size", request.url.queryParameter("sort"))
        assertEquals("desc", request.url.queryParameter("order"))
        assertEquals(2, sizes.channels.size)
        assertEquals(2_800_000_000L, sizes.channels[0].mediaSize)
        assertEquals("One", sizes.channels[0].channel?.name)
        assertNull(sizes.channels[1].channel)
        assertEquals(251_000L, sizes.channels[0].subscribers)
        assertNull(sizes.channels[1].subscribers)
        assertEquals(4, sizes.total.videos)
        assertEquals("2026-12-18T10:00:00+00:00", sizes.indexed)
    }
}
