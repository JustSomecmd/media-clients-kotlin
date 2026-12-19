package dev.jdtech.jellyfin.jrwi

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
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

    @Test
    fun aSaveWithoutFinishedLeavesItToTheArchiverAndSaysWhoSavedIt() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"post_id":300,"position":12.5,"finished":false,"device":"Pixel","player":"p1"}"""
                )
                .build()
        )

        val saved =
            api().setProgress(300, 12.5, 600.0, finished = null, device = "Pixel", player = "p1")

        assertEquals("Pixel", saved.device)
        assertEquals("p1", saved.player)
        val body = server.takeRequest().body?.utf8() ?: ""
        assertEquals(false, body.contains("finished"))
        assertEquals(true, body.contains("\"player\":\"p1\""))
    }

    @Test
    fun nextIsNullAfterTheLastItem() = runTest {
        server.enqueue(MockResponse.Builder().body("""{"id":301,"title":"Next one"}""").build())
        server.enqueue(MockResponse.Builder().body("null").build())

        assertEquals(301L, api().getNext(300, kind = "video")?.id)
        assertNull(api().getNext(301))
        val first = server.takeRequest()
        assertEquals("/api/items/300/next", first.url.encodedPath)
        assertEquals("video", first.url.queryParameter("kind"))
    }

    @Test
    fun eventsAfterAnId() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body("""[{"id":12,"type":"new_post","at":"2026-12-02T08:00:00+00:00"}]""")
                .build()
        )

        assertEquals(12L, api().getEvents(after = 11).single().id)
        assertEquals("11", server.takeRequest().url.queryParameter("after"))
    }

    @Test
    fun whatFollowsAnEpisode() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"item_id":300,"rolled":[
                    {"id":297,"title":"Rolled","covers":[289,300],"after_this":true,
                     "progress":{"position":12.0,"finished":true}},
                    {"id":290,"title":"Older","covers":[300,301],"after_this":false}],
                    "next":{"id":301,"title":"Next one"},"extra":1}"""
                )
                .build()
        )
        server.enqueue(
            MockResponse.Builder()
                .body("""{"links":[{"rolled":297,"episodes":[289,300]}]}""")
                .build()
        )

        val after = api().getAfter(298, kind = "audio")
        assertEquals(300L, after.itemId)
        assertEquals(listOf(297L), after.rolledNow.map { it.id })
        assertEquals(listOf(289L, 300L), after.rolledNow.single().covers)
        assertEquals(301L, after.next?.id)
        val request = server.takeRequest()
        assertEquals("/api/items/298/after", request.url.encodedPath)
        assertEquals("audio", request.url.queryParameter("kind"))
        assertNull(request.url.queryParameter("include_locked"))

        assertEquals(listOf(289L, 300L), api().getRolled("riptide").links.single().episodes)
        assertEquals("riptide", server.takeRequest().url.queryParameter("show"))
    }

    @Test
    fun audioPicture() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"id":300,"audio":{"post_id":298,"url":"/a.m4a","image":"/media/riptide-audio.jpg"}}"""
                )
                .build()
        )

        assertEquals("/media/riptide-audio.jpg", api().getItem(300).audio?.image)
    }

    @Test
    fun upNext() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"items":[{"show":"riptide","reason":"rolled","item":{"id":297,"title":"Rolled"},
                    "after":289,"version":"audio","post_id":298,"last_watched":"2026-12-13T10:02:00+00:00"},
                    {"show":"wonderlust","reason":"next","item":{"id":400,"title":"Locked","locked":true},
                    "after":399,"version":null,"post_id":400}]}"""
                )
                .build()
        )
        server.enqueue(MockResponse.Builder().body("""{"show":"riptide","hidden":true}""").build())
        server.enqueue(MockResponse.Builder().body("""{"show":"riptide","hidden":false}""").build())

        val upNext = api().getUpNext(limit = 20)
        assertEquals(listOf("riptide", "wonderlust"), upNext.map { it.show })
        assertTrue(upNext[0].rolled)
        assertEquals(298L, upNext[0].postId)
        assertEquals("audio", upNext[0].version)
        assertNull(upNext[1].version)
        assertEquals("20", server.takeRequest().url.queryParameter("limit"))

        api().hideUpNext("riptide")
        val hide = server.takeRequest()
        assertEquals("POST", hide.method)
        assertEquals("/api/up-next/hide", hide.url.encodedPath)

        api().unhideUpNext("riptide")
        val unhide = server.takeRequest()
        assertEquals("DELETE", unhide.method)
        assertEquals("riptide", unhide.url.queryParameter("show"))
    }

    @Test
    fun site() = runTest {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"logo":"/files/site/assets/logo.webp","background":{"url":"/files/site/assets/bg.png",
                    "width":1024,"height":1024,"repeat":"repeat","position":"top center","size":"contain",
                    "source":"https://example.test/bg-2.png"},"background_on":true}"""
                )
                .build()
        )
        server.enqueue(
            MockResponse.Builder()
                .body("""{"logo":null,"background":null,"background_on":false}""")
                .build()
        )

        val site = api().getSite()
        assertEquals("/api/site", server.takeRequest().url.encodedPath)
        assertEquals("/files/site/assets/logo.webp", site.logo)
        assertEquals(1024, site.background?.width)
        assertEquals("contain", site.background?.size)
        assertTrue(site.backgroundOn)

        val none = api().getSite()
        assertNull(none.background)
        assertNull(none.logo)
    }
}
