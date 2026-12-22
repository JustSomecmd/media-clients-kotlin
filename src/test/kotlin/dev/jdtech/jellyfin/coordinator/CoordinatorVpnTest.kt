package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorVpnTest {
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
    fun state() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"status":"running","address":{"public_ip":"203.0.113.2","country":"Iceland",
                    "city":"Reykjavik"},"switching":false,"error":null,"attempts":2,
                    "spell":{"started":1766400000.0,"used":1},
                    "last":{"at":"2026-12-22T10:00:00+00:00","why":"bot detection",
                    "by":"automatic, 1 of 2","from":{"public_ip":"203.0.113.1"},
                    "to":{"public_ip":"203.0.113.2"},"tries":1,"seconds":9.4,
                    "same_address":false}}"""
                )
                .build()
        )
        val vpn = api.getVpn()
        assertEquals("/api/vpn", server.takeRequest().url.encodedPath)
        assertEquals("203.0.113.2", vpn.address?.publicIp)
        assertEquals("Reykjavik", vpn.address?.city)
        assertEquals(CoordinatorVpnWhy.BOT_DETECTION, vpn.last?.why)
        assertEquals("203.0.113.1", vpn.last?.from?.publicIp)
        assertFalse(vpn.switching)
    }

    @Test
    fun switch() = runBlocking {
        server.enqueue(MockResponse.Builder().code(202).body("""{"started":true}""").build())
        assertTrue(api.switchVpn())
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/vpn/switch", request.url.encodedPath)
    }

    @Test
    fun alreadySwitching() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(409)
                .body("""{"error":"A new server is already being picked","code":"busy"}""")
                .build()
        )
        assertFalse(api.switchVpn())
    }
}
