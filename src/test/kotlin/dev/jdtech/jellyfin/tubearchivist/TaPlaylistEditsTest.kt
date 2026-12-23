package dev.jdtech.jellyfin.tubearchivist

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest

/** Edits playlists on a TubeArchivist that moves videos as the real one does. */
class TaPlaylistEditsTest {
    private lateinit var server: MockWebServer
    private lateinit var api: TaApi

    // The playlists by ID, the watched videos, and whether they're hidden
    private val playlists = linkedMapOf<String, MutableList<String>>()
    private val watched = mutableSetOf<String>()
    private var hideWatched = false
    private val missing = mutableSetOf<String>()
    private var moves = 0

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.dispatcher =
            object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = answer(request)
            }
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

    private fun answer(request: RecordedRequest): MockResponse {
        val id = request.url.encodedPath.trimEnd('/').substringAfterLast('/')
        if (request.method == "DELETE") {
            playlists.remove(id)
            return MockResponse.Builder().code(204).build()
        }
        if (request.method == "GET") return playlist(id)
        val body = Json.parseToJsonElement(request.body!!.utf8()).jsonObject
        body["playlist_name"]?.let {
            playlists["made"] = mutableListOf()
            return playlist("made")
        }
        val videos = playlists.getValue(id)
        val video = body.getValue("video_id").jsonPrimitive.content
        val action = body.getValue("action").jsonPrimitive.content
        if (action == "create") {
            if (video in missing) return MockResponse.Builder().code(400).build()
            if (video !in videos) videos += video
        } else {
            moves++
            val from = videos.indexOf(video)
            val step = { by: Int ->
                var to = from + by
                while (hideWatched && videos.getOrNull(to) in watched) to += by
                to.coerceIn(0, videos.lastIndex)
            }
            val to =
                when (action) {
                    "up" -> step(-1)
                    "down" -> step(1)
                    "top" -> 0
                    else -> videos.lastIndex
                }
            videos.removeAt(from)
            videos.add(to, video)
        }
        return playlist(id)
    }

    private fun playlist(id: String): MockResponse {
        val entries =
            playlists.getValue(id).joinToString {
                """{"youtube_id":"$it","title":"$it","downloaded":true}"""
            }
        return MockResponse.Builder()
            .body(
                """{"playlist_id":"$id","playlist_type":"custom","playlist_entries":[$entries]}"""
            )
            .build()
    }

    private fun letters(last: Char) = ('a'..last).map { it.toString() }.toMutableList()

    @Test
    fun everyMoveEndsUpWhereItShould() = runTest {
        val all = letters('g')
        for (hidden in listOf(false, true)) {
            hideWatched = hidden
            watched += listOf("c", "d")
            for (video in all) {
                for (after in all - video + null) {
                    playlists["p"] = all.toMutableList()
                    val moved = api.moveInCustomPlaylist("p", video, after)

                    val wanted = (all - video).toMutableList()
                    wanted.add(if (after == null) 0 else wanted.indexOf(after) + 1, video)
                    assertEquals(wanted, playlists["p"], "$video after $after")
                    assertEquals(wanted, moved.entries.map { it.youtubeId })
                }
            }
        }
    }

    @Test
    fun aMoveTakesTheFewestRequests() = runTest {
        playlists["p"] = letters('z')
        api.moveInCustomPlaylist("p", "m", "n")
        assertEquals(1, moves)

        moves = 0
        api.moveInCustomPlaylist("p", "p", null)
        assertEquals(1, moves)

        moves = 0
        api.moveInCustomPlaylist("p", "b", "y")
        assertEquals(2, moves)
    }

    @Test
    fun aVideoThatIsNotInItMovesNothing() = runTest {
        playlists["p"] = letters('c')
        api.moveInCustomPlaylist("p", "x", null)
        api.moveInCustomPlaylist("p", "a", "x")

        assertEquals(letters('c'), playlists["p"])
        assertEquals(0, moves)
    }

    @Test
    fun renamingTakesTheVideosOver() = runTest {
        playlists["p"] = letters('d')
        val renamed = api.renameCustomPlaylist("p", "Another name")

        assertEquals("made", renamed.id)
        assertEquals(mapOf("made" to letters('d')), playlists.toMap())
    }

    @Test
    fun aRenameThatFailsLeavesTheOldPlaylist() = runTest {
        playlists["p"] = letters('d')
        missing += "c"
        assertFailsWith<TaApiException> { api.renameCustomPlaylist("p", "Another name") }

        assertEquals(mapOf("p" to letters('d')), playlists.toMap())
    }

    @Test
    fun deletingAPlaylistKeepsItsVideos() = runTest {
        playlists["p"] = letters('b')
        api.deletePlaylist("p")

        val request = server.takeRequest()
        assertEquals("false", request.url.queryParameter("delete_videos"))
        assertTrue(playlists.isEmpty())
    }

    @Test
    fun aPlaylistIsOrderedByItsVideos() {
        fun video(id: String, published: String?, views: Long?, title: String) =
            TaVideo(
                youtubeId = id,
                title = title,
                published = published,
                stats = views?.let { TaStats(viewCount = it) },
            )
        val videos =
            listOf(
                video("a", "2026-02-01", 5, "Second"),
                video("b", null, null, "third"),
                video("c", "2026-03-01", 1, "First"),
            )
        fun ids(order: TaPlaylistOrder) = order.apply(videos).joinToString("") { it.youtubeId }

        assertEquals("abc", ids(TaPlaylistOrder.PLAYLIST))
        assertEquals("cba", ids(TaPlaylistOrder.PLAYLIST_REVERSED))
        assertEquals("cab", ids(TaPlaylistOrder.NEWEST))
        assertEquals("acb", ids(TaPlaylistOrder.OLDEST))
        assertEquals("acb", ids(TaPlaylistOrder.MOST_VIEWED))
        assertEquals("cab", ids(TaPlaylistOrder.TITLE))
        assertEquals("abc", ids(TaPlaylistOrder.LONGEST))
        assertEquals(TaPlaylistOrder.PLAYLIST, TaPlaylistOrder.fromName("gone"))
    }
}
