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
import kotlinx.serialization.json.jsonObject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorPlaylistsTest {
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

    /** The next request, as its method, path and body. */
    private fun sent(): Pair<String, String> {
        val request = server.takeRequest()
        return "${request.method} ${request.url.encodedPath}" to request.body?.utf8().orEmpty()
    }

    private val changed =
        """{"playlist":{"playlist_id":"TA_1","playlist_name":"Mine","playlist_type":"custom",
        "playlist_entries":[{"youtube_id":"a","title":"A","idx":0,"downloaded":true}]},
        "complete":true,"error":null}"""

    @Test
    fun aPlaylistWithItsVideos() = runBlocking {
        answer(
            """{"playlist":{"playlist_id":"PL1","playlist_name":"One","playlist_type":"regular",
            "playlist_entries":[{"youtube_id":"a","title":"A","idx":0,"downloaded":true}]},
            "videos":[{"youtube_id":"a","title":"A","published":"2026-01-01","active":true,
            "vid_last_refresh":1766400000,"date_downloaded":1766400000,"vid_type":"videos",
            "vid_thumb_url":"/cache/videos/a.jpg","channel":{"channel_id":"UC1",
            "channel_name":"C"},"player":{"watched":false,"position":12.5,"duration":60},
            "stats":{"view_count":3}},{"youtube_id":"b","title":"B"}]}"""
        )
        val answer = api.getPlaylist("PL1")

        assertEquals("GET /api/playlists/PL1", sent().first)
        assertEquals("One", answer.playlist.name)
        assertEquals(listOf("a", "b"), answer.videos.map { it.youtubeId })
        assertEquals("C", answer.videos.first().channel?.name)
        assertEquals(12.5, answer.videos.first().player?.position)
    }

    @Test
    fun everyPlaylistSaysHowManyItHas() = runBlocking {
        answer(
            """{"playlists":[{"playlist_id":"PL1","playlist_name":"One","playlist_type":"regular",
            "entry_count":7,"downloaded_count":5}]}"""
        )
        val playlists = api.getPlaylists("regular")

        assertEquals("regular", server.takeRequest().url.queryParameter("type"))
        assertEquals(7, playlists.single().videoCount)
    }

    @Test
    fun changesSendWhatTheContractAsks() = runBlocking {
        repeat(8) { answer(changed) }
        val added = api.addToPlaylist("TA_1", listOf("a", "a", "b"))
        api.addToPlaylist("TA_1", listOf("a"), CoordinatorPlaylistPlace.After(null))
        api.addToPlaylist("TA_1", listOf("a"), CoordinatorPlaylistPlace.After("b"))
        api.removeFromPlaylist("TA_1", listOf("a"))
        api.moveInPlaylist("TA_1", "a", null)
        api.moveInPlaylist("TA_1", "a", "b")
        api.renamePlaylist("TA_1", "Another")
        api.makePlaylist("Mine", listOf("a"))

        assertEquals(listOf("a"), added.playlist?.entries?.map { it.youtubeId })
        val add = "POST /api/playlists/TA_1/add"
        assertEquals(add to """{"youtube_ids":["a","b"]}""", sent())
        assertEquals(add to """{"youtube_ids":["a"],"after":null}""", sent())
        assertEquals(add to """{"youtube_ids":["a"],"after":"b"}""", sent())
        assertEquals("POST /api/playlists/TA_1/remove" to """{"youtube_ids":["a"]}""", sent())
        val move = "POST /api/playlists/TA_1/move"
        assertEquals(move to """{"youtube_id":"a","after":null}""", sent())
        assertEquals(move to """{"youtube_id":"a","after":"b"}""", sent())
        assertEquals("POST /api/playlists/TA_1/rename" to """{"name":"Another"}""", sent())
        assertEquals("POST /api/playlists" to """{"name":"Mine","youtube_ids":["a"]}""", sent())
    }

    @Test
    fun aLongChangeIsPending() = runBlocking {
        answer("""{"pending":true,"playlist_id":null}""", code = 202)
        val made = api.makePlaylist("Mine", listOf("a"))

        assertTrue(made.pending)
        assertNull(made.playlist)
    }

    @Test
    fun aDeletedPlaylistAnswersNone() = runBlocking {
        answer("""{"playlist":null,"deleted":"TA_1","complete":true,"error":null}""")
        val deleted = api.deletePlaylist("TA_1")

        assertEquals("DELETE /api/playlists/TA_1", sent().first)
        assertNull(deleted.playlist)
        assertFalse(deleted.pending)
    }

    @Test
    fun aPlaylistThatIsGone() = runBlocking {
        answer("""{"error":"TubeArchivist hasn't this playlist","code":"not_found"}""", code = 404)
        val error = assertFailsWith<CoordinatorApiException> { api.getPlaylist("PL1") }

        assertEquals(CoordinatorApi.NOT_FOUND, error.errorCode)
    }

    @Test
    fun theDevicesNameComesWithTheKeptPing() = runBlocking {
        answer(
            """{"name":"media-coordinator","features":["playlists"],"device":{"name":"Pixel"}}"""
        )

        assertTrue(api.has(CoordinatorFeature.PLAYLISTS))
        assertEquals("Pixel", api.deviceName())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun theEventSaysWhatChanged() {
        val event =
            CoordinatorEvent(
                id = 1,
                type = CoordinatorEventType.PLAYLIST_CHANGED,
                data =
                    Json.parseToJsonElement(
                            """{"playlist_id":"TA_1","what":"renamed","new_id":"TA_2",
                            "device":"Pixel","complete":true,"error":null}"""
                        )
                        .jsonObject,
            )

        assertEquals(CoordinatorPlaylistEvent.RENAMED, event.playlistChange?.what)
        assertEquals("TA_2", event.playlistChange?.newId)
    }
}
