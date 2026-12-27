package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

/** Contract v0.23: the search, and the apps' own configurations. */
class CoordinatorSearchTest {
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

    private fun answer(body: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(body).build())

    @Test
    fun eachKindWithWhatWasForgiven() = runBlocking {
        answer(
            """{"q":"harbor","channels":[{"channel_id":"UC1","name":"Harbour Workshop","videos":214,
            "listed":true,"channel":{"channel_id":"UC1","channel_name":"Harbour Workshop"},
            "near":true}],"playlists":[{"playlist":{"playlist_id":"PL1","playlist_name":"Harbor",
            "entry_count":3},"near":false}],"videos":[{"youtube_id":"a","title":"Harbour tour",
            "channel":{"channel_id":"UC2","channel_name":"C"},"near":true}],
            "total":{"channels":1,"playlists":1,"videos":37},
            "exact":{"channels":0,"playlists":1,"videos":0},
            "indexed":"2026-12-27T18:00:00+00:00"}"""
        )
        val found = api.search("harbor & more", videosPage = 2)

        val request = server.takeRequest()
        assertEquals("/api/search", request.url.encodedPath)
        assertEquals("harbor & more", request.url.queryParameter("q"))
        assertEquals("30", request.url.queryParameter("videos"))
        assertEquals("2", request.url.queryParameter("videos_page"))
        assertEquals("Harbour Workshop", found.channels.single().item.channel?.name)
        assertEquals(214, found.channels.single().item.videos)
        assertTrue(found.channels.single().near)
        assertEquals(3, found.playlists.single().item.videoCount)
        assertFalse(found.playlists.single().near)
        assertEquals("a", found.videos.single().item.youtubeId)
        assertEquals(37, found.total.videos)
        assertEquals(0, found.exact.videos)
        assertEquals("2026-12-27T18:00:00+00:00", found.indexed)
    }

    @Test
    fun beforeTheTitlesWereKept() = runBlocking {
        answer(
            """{"q":"x","channels":[],"playlists":[],"videos":[],
            "total":{"channels":0,"playlists":0,"videos":0},"exact":{},"indexed":null}"""
        )
        val found = api.search("x")

        assertNull(server.takeRequest().url.queryParameter("videos_page"))
        assertNull(found.indexed)
        assertTrue(found.videos.isEmpty())
    }

    @Test
    fun aConfigurationIsSentWhole() = runBlocking {
        answer("""{"id":"pixel-9-7_tubedroid-20261227T180412Z","saved":true}""")
        val config = buildJsonObject { put("theme", JsonPrimitive("dark")) }
        val saved = api.saveClientConfig("tubedroid", "1.2.0", 1, config)

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("/api/client-configs", request.url.encodedPath)
        val sent = Json.parseToJsonElement(request.body?.utf8().orEmpty()).jsonObject
        assertEquals(JsonPrimitive("tubedroid"), sent["app"])
        assertEquals(JsonPrimitive(1), sent["format"])
        assertEquals(config, sent["config"])
        assertTrue(saved.saved)
        assertEquals("pixel-9-7_tubedroid-20261227T180412Z", saved.id)
    }

    @Test
    fun oneWithATokenIsRefused() = runBlocking {
        answer(
            """{"error":"config seems to have a token in it, at a.b","code":"has_secret"}""",
            400,
        )
        val refused =
            assertFailsWith<CoordinatorApiException> {
                api.saveClientConfig("tubedroid", null, 1, buildJsonObject {})
            }
        assertEquals(CoordinatorApi.HAS_SECRET, refused.errorCode)
    }

    @Test
    fun thoseKeptAndOneOfThem() = runBlocking {
        val head =
            """"id":"pixel-9-7_tubedroid-20261227T180412Z","device":"Pixel 9","device_id":7,
            "this_device":true,"app":"tubedroid","app_version":"1.2.0","format":1,
            "made":"2026-12-27T18:04:10+00:00","saved":"2026-12-27T18:04:12+00:00""""
        answer("""{"configs":[{$head,"checked":"2026-12-28T18:04:12+00:00","bytes":812}]}""")
        answer("""{$head,"config":{"theme":"dark"}}""")

        val kept = api.getClientConfigs().single()
        assertEquals("Pixel 9", kept.device)
        assertTrue(kept.thisDevice)
        assertEquals(812, kept.bytes)
        assertNull(kept.config)
        server.takeRequest()

        val whole = api.getClientConfig(kept.id)
        assertEquals(
            "/api/client-configs/pixel-9-7_tubedroid-20261227T180412Z",
            server.takeRequest().url.encodedPath,
        )
        assertEquals(JsonPrimitive("dark"), whole.config?.get("theme"))
    }
}
