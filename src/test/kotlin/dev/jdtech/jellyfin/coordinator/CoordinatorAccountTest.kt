package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSession
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorAccountTest {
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

    private fun json(body: String) =
        MockResponse.Builder().addHeader("Content-Type", "application/json").body(body).build()

    @Test
    fun settingsAreReadAndChanged() = runBlocking {
        server.enqueue(
            json(
                """{"settings":{"accent_color":"#336699","autoplay":true,
                "jrwi_show_color.7":{"main":"#112233","accent":null}},
                "updated":{"accent_color":"2026-12-15T10:00:00+00:00","subtitle_language":"2026-12-15T12:00:00+00:00"}}"""
            )
        )
        server.enqueue(
            json(
                """{"settings":{"autoplay":true},"updated":{},"applied":["subtitle_language"],"kept":["autoplay"]}"""
            )
        )

        val held = api.getSettings()
        val changed =
            api.changeSettings(
                mapOf(
                    SharedSettings.AUTOPLAY to JsonPrimitive(false),
                    SharedSettings.SUBTITLE_LANGUAGE to JsonNull,
                ),
                updated = mapOf(SharedSettings.AUTOPLAY to "2026-12-15T11:00:00+00:00"),
                updatedAt = "2026-12-15T11:05:00+00:00",
            )

        assertEquals("/api/settings", server.takeRequest().url.encodedPath)
        val patch = server.takeRequest()
        assertEquals("PATCH", patch.method)
        val body = Json.parseToJsonElement(patch.body?.utf8() ?: "").jsonObject
        assertEquals(JsonNull, body["settings"]!!.jsonObject["subtitle_language"])
        assertEquals(JsonPrimitive(false), body["settings"]!!.jsonObject["autoplay"])
        assertEquals(JsonPrimitive("2026-12-15T11:05:00+00:00"), body["updated_at"])
        assertEquals("#336699", SharedSettings.string(held.settings[SharedSettings.ACCENT_COLOR]))
        assertEquals(true, SharedSettings.boolean(held.settings[SharedSettings.AUTOPLAY]))
        assertEquals(
            JrwiShowColor("#112233", null),
            SharedSettings.showColor(held.settings[SharedSettings.jrwiShowColorKey("7")]),
        )
        assertTrue("subtitle_language" in held.updated)
        assertEquals(listOf("autoplay"), changed.kept)
    }

    @Test
    fun showColourKeysAndValues() {
        assertEquals("12", SharedSettings.jrwiShowId("jrwi_show_color.12"))
        assertNull(SharedSettings.jrwiShowId("accent_color"))
        assertNull(SharedSettings.jrwiShowId("jrwi_show_color."))
        assertEquals(JsonNull, SharedSettings.value(JrwiShowColor()))
        val value = SharedSettings.value(JrwiShowColor(accent = "#AABBCC")) as JsonObject
        assertEquals(JsonNull, value["main"])
        assertNull(SharedSettings.long(JsonPrimitive("5")))
        assertEquals(5000L, SharedSettings.long(JsonPrimitive(5000)))
    }

    @Test
    fun playlistSessionsAreReadAndSaved() = runBlocking {
        server.enqueue(
            json(
                """{"sessions":[{"playlistId":"PL1","playlistName":"One","videoId":"v1","updatedAt":1765800000000}]}"""
            )
        )
        server.enqueue(json("""{"sessions":[],"kept":true}"""))

        val sessions = api.getPlaylistSessions()
        val saved = api.savePlaylistSession(TaPlaylistSession("PL 2", "Two", "v2", 1765800000001))

        assertEquals("/api/playlist-sessions", server.takeRequest().url.encodedPath)
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/playlist-sessions/PL%202", put.url.encodedPath)
        val body = Json.parseToJsonElement(put.body?.utf8() ?: "").jsonObject
        assertEquals(JsonPrimitive(false), body["done"])
        assertEquals(1, sessions.size)
        assertEquals(false, sessions[0].done)
        assertTrue(saved.kept)
    }

    @Test
    fun serversCarryAddressesOnly() = runBlocking {
        server.enqueue(
            json(
                """{"tubearchivist":{"url":"http://server.example.test:8000"},"archiver":null,"jellyfin":{"url":null}}"""
            )
        )

        val servers = api.getServers()

        assertEquals("/api/servers", server.takeRequest().url.encodedPath)
        assertEquals("http://server.example.test:8000", servers.tubearchivist?.url)
        assertNull(servers.archiver)
        assertNull(servers.jellyfin?.url)
    }

    @Test
    fun accountEventsAreRead() {
        val settings =
            CoordinatorEvent(
                1,
                CoordinatorEventType.SETTINGS_CHANGED,
                data =
                    Json.parseToJsonElement(
                            """{"keys":["autoplay"],"settings":{"autoplay":false},"device":"Desktop"}"""
                        )
                        .jsonObject,
            )
        val session =
            CoordinatorEvent(
                2,
                CoordinatorEventType.PLAYLIST_SESSION_CHANGED,
                data =
                    Json.parseToJsonElement(
                            """{"session":{"playlistId":"PL1","playlistName":"One","videoId":"v1",
                            "updatedAt":1,"done":true},"device":"Jellyfin"}"""
                        )
                        .jsonObject,
            )

        assertEquals("Desktop", settings.settingsChange?.device)
        assertEquals(JsonPrimitive(false), settings.settingsChange?.settings?.get("autoplay"))
        assertNull(settings.playlistSessionChange)
        assertEquals(true, session.playlistSessionChange?.session?.done)
        assertEquals("Jellyfin", session.playlistSessionChange?.device)
    }

    @Test
    fun sessionVideosAreRead() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .addHeader("Content-Type", "application/json")
                .body(
                    """{"sessions":[
                    {"playlistId":"PL1","playlistName":"One","videoId":"a","updatedAt":3,"done":false,
                     "video":{"youtube_id":"b","title":"Bee"},"number":2,"count":5,
                     "playlist":{"name":"One","channel_name":"Chan"}},
                    {"playlistId":"PL2","playlistName":"Two","videoId":"c","updatedAt":2,"done":false,
                     "video":null,"number":null,"count":null,"playlist":null},
                    {"playlistId":"PL3","playlistName":"Three","videoId":"d","updatedAt":1,"done":true}
                    ]}"""
                )
                .build()
        )

        val sessions = api.getPlaylistSessionVideos()

        val request = server.takeRequest()
        assertEquals("/api/playlist-sessions", request.url.encodedPath)
        assertEquals("1", request.url.queryParameter("video"))
        assertEquals(3, sessions.size)
        assertEquals("b", sessions[0].video?.youtubeId)
        assertEquals(2, sessions[0].number)
        assertEquals(5, sessions[0].count)
        assertEquals("Chan", sessions[0].playlist?.channelName)
        assertTrue(sessions[0].resolved)
        assertTrue(sessions[1].gone)
        assertEquals(false, sessions[2].resolved)
        assertEquals("d", sessions[2].session.videoId)
    }
}
