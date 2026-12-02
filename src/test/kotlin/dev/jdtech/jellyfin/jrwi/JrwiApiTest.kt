package dev.jdtech.jellyfin.jrwi

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class JrwiApiTest {
    private lateinit var server: MockWebServer

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.start()
    }

    @AfterTest
    fun stop() {
        server.close()
    }

    private fun api(url: String? = server.url("/").toString(), token: String? = "secret") =
        JrwiApi(
            object : JrwiConfig {
                override val url = url
                override val token = token
            }
        )

    @Test
    fun checkPingsWithoutTheTokenThenChecksItOnTheStatus() = runTest {
        server.enqueue(
            MockResponse.Builder().body("""{"name":"jrwi-archiver","version":"0.14.17"}""").build()
        )
        server.enqueue(MockResponse.Builder().body("""{"running":false}""").build())

        val version = api(url = null, token = null).check(server.url("/").toString(), " secret ")

        assertEquals("0.14.17", version)
        val ping = server.takeRequest()
        assertEquals("/api/ping", ping.url.encodedPath)
        assertNull(ping.headers["Authorization"])
        val status = server.takeRequest()
        assertEquals("/api/status", status.url.encodedPath)
        assertEquals("Token secret", status.headers["Authorization"])
    }

    @Test
    fun tokenOnlyGoesToTheArchiversOwnAddresses() {
        val api = api(url = "http://archiver.lan:8000/")
        assertEquals(
            "http://archiver.lan:8000/files/a.webp?token=secret",
            api.fileUrlWithToken("/files/a.webp"),
        )
        assertEquals(
            "https://example.com/a.webp",
            api.fileUrlWithToken("https://example.com/a.webp"),
        )
        assertEquals("http://archiver.lan:9000/a", api.withToken("http://archiver.lan:9000/a"))
    }

    @Test
    fun fileUrlJoinsPathsOntoTheAddress() {
        val api = api(url = "http://archiver.lan/ ")
        assertEquals("http://archiver.lan/files/x", api.fileUrl("files/x"))
        assertEquals("http://archiver.lan/files/x", api.fileUrl("/files/x"))
        assertNull(api.fileUrl(""))
        assertNull(api(url = null).fileUrl("/files/x"))
    }
}
