package dev.jdtech.jellyfin.net

import dev.jdtech.jellyfin.coordinator.CoordinatorApi
import dev.jdtech.jellyfin.coordinator.CoordinatorConfig
import dev.jdtech.jellyfin.jrwi.JrwiApi
import dev.jdtech.jellyfin.jrwi.JrwiConfig
import dev.jdtech.jellyfin.tubearchivist.TaApi
import dev.jdtech.jellyfin.tubearchivist.TaConfig
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class OfflineGateTest {
    private lateinit var server: MockWebServer
    private var online = false

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @AfterTest
    fun stop() {
        server.close()
    }

    private val url
        get() = server.url("/").toString()

    @Test
    fun noRequestReachesAServerWhileOffline() = runTest {
        val ta =
            TaApi(
                object : TaConfig {
                    override val url = this@OfflineGateTest.url
                    override val token = "t"
                    override val online
                        get() = this@OfflineGateTest.online
                }
            )
        val jrwi =
            JrwiApi(
                object : JrwiConfig {
                    override val url = this@OfflineGateTest.url
                    override val token = "t"
                    override val online
                        get() = this@OfflineGateTest.online
                }
            )
        val coordinator =
            CoordinatorApi(
                object : CoordinatorConfig {
                    override val url = this@OfflineGateTest.url
                    override val token = "t"
                    override val online
                        get() = this@OfflineGateTest.online
                }
            )

        runCatching { ta.getVideo("v") }
        runCatching { jrwi.getStatus() }
        runCatching { coordinator.getPing() }
        assertEquals(0, server.requestCount)

        online = true
        server.enqueue(MockResponse.Builder().body("""{"running":false}""").build())
        jrwi.getStatus()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun theRefusalIsAnIoException() = runTest {
        val jrwi =
            JrwiApi(
                object : JrwiConfig {
                    override val url = this@OfflineGateTest.url
                    override val token = "t"
                    override val online = false
                }
            )
        assertFailsWith<java.io.IOException> { jrwi.getStatus() }
    }
}
