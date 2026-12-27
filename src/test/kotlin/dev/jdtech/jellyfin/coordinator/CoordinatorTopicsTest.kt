package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorTopicsTest {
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

    /** The next request, as its method and address, and its body. */
    private fun sent(): Pair<String, String> {
        val request = server.takeRequest()
        val query = request.url.encodedQuery?.let { "?$it" }.orEmpty()
        return "${request.method} ${request.url.encodedPath}$query" to
            request.body?.utf8().orEmpty()
    }

    private val topic =
        """{"topic":{"id":"t_1","name":"Woodworking","videos":14,"unseen":2,"channels":1,
        "newest_download":1798380000,"thumbs":["/cache/videos/a.jpg"]}}"""

    @Test
    fun everyTopicInOrder() = runBlocking {
        answer(
            """{"topics":[{"id":"t_1","name":"Woodworking","videos":14,"unseen":2,"channels":1,
            "newest_download":1798380000,"thumbs":["/a.jpg","/b.jpg"]},
            {"id":"t_2","name":"Empty","videos":0,"unseen":0,"channels":0,
            "newest_download":null,"thumbs":[]}],
            "unsorted":{"id":"unsorted","videos":31,"unseen":4,"newest_download":1798390000,
            "thumbs":["/c.jpg"]},"rule":{"channel_videos":5},"indexed":null}"""
        )
        val topics = api.getTopics()

        assertEquals("GET /api/topics", sent().first)
        assertEquals(listOf("Woodworking", "Empty"), topics.topics.map { it.name })
        assertEquals(31, topics.unsorted.videos)
        assertNull(topics.unsorted.name)
        assertNull(topics.topics.last().newestDownload)
        assertEquals(5, topics.rule.channelVideos)
        assertNull(topics.indexed)
    }

    @Test
    fun aPageOfVideosWithWhereTheyMayBelong() = runBlocking {
        answer(
            """{"videos":[{"youtube_id":"a","title":"A","channel":{"channel_id":"UC1",
            "channel_name":"C"},"player":{"watched":true},"topic_by":null,
            "suggested":{"topic_id":"t_1","name":"Woodworking"}},
            {"youtube_id":"b","title":"B","topic_by":null,
            "suggested":{"topic_id":null,"name":"Howto & Style"}},
            {"youtube_id":"c","title":"C","topic_by":"channel"}],
            "page":2,"size":25,"total":31,"indexed":"2026-12-27T18:00:00+00:00"}"""
        )
        val page = api.getTopicVideos(CoordinatorTopic.UNSORTED, page = 2, oldestFirst = true)

        assertEquals(
            "GET /api/topics/unsorted/videos?page=2&size=25&sort=downloaded&order=asc",
            sent().first,
        )
        assertEquals(31, page.total)
        assertEquals(listOf("a", "b", "c"), page.videos.map { it.video.youtubeId })
        assertEquals("C", page.videos.first().video.channel?.name)
        assertEquals("t_1", page.videos[0].suggested?.topicId)
        assertNull(page.videos[1].suggested?.topicId)
        assertEquals("Howto & Style", page.videos[1].suggested?.name)
        assertEquals(CoordinatorTopicVideo.BY_CHANNEL, page.videos[2].topicBy)
        assertNull(page.videos[2].suggested)
    }

    @Test
    fun allOfThemById() = runBlocking {
        answer("""{"youtube_ids":["b","a"],"total":2,"indexed":null}""")
        assertEquals(listOf("b", "a"), api.getTopicVideoIds("t_1", published = true).youtubeIds)
        assertEquals("GET /api/topics/t_1/videos?only=ids&sort=published&order=desc", sent().first)
    }

    @Test
    fun whereThingsAre() = runBlocking {
        answer(
            """{"videos":[{"youtube_id":"a","topic_id":"t_1","topic_by":"video"},
            {"youtube_id":"b","topic_id":null,"topic_by":null}],
            "channels":[{"channel_id":"UC1","topic_id":null,"pinned":true,"listed":true}]}"""
        )
        val of = api.getTopicsOf(listOf("a", "b"), listOf("UC1"))

        assertEquals("GET /api/topics/of?youtube_ids=a%2Cb&channel_ids=UC1", sent().first)
        assertEquals(listOf("t_1", null), of.videos.map { it.topicId })
        assertTrue(of.channels.single().pinned)
    }

    @Test
    fun changesSayWhatTheyChange() = runBlocking {
        answer(topic)
        assertEquals("t_1", api.makeTopic("Woodworking").id)
        assertEquals("POST /api/topics" to """{"name":"Woodworking"}""", sent())

        answer(topic)
        api.renameTopic("t_1", "Wood")
        assertEquals("PATCH /api/topics/t_1" to """{"name":"Wood"}""", sent())

        answer(topic)
        api.moveTopic("t_1", after = null)
        assertEquals("PATCH /api/topics/t_1" to """{"after":null}""", sent())

        answer("""{"topic":null,"deleted":"t_1"}""")
        api.deleteTopic("t_1")
        assertEquals("DELETE /api/topics/t_1", sent().first)

        answer("""{"channel_id":"UC1","topic_id":null,"pinned":true,"listed":true}""")
        assertTrue(api.pinChannel("UC1", true).listed)
        assertEquals("PUT /api/topics/pins/UC1" to """{"pinned":true}""", sent())

        answer("""{"rule":{"channel_videos":null}}""")
        assertNull(api.setTopicRule(null).channelVideos)
        assertEquals("PUT /api/topics/rule" to """{"channel_videos":null}""", sent())

        answer("""{"read":true}""")
        api.channelsChanged()
        assertEquals("POST /api/channels/changed" to "{}", sent())
    }

    @Test
    fun placingAndTakingAway() = runBlocking {
        answer(topic.dropLast(1) + ""","changed":2,"not_taken":["nope"]}""")
        val placed = api.place("t_1", listOf("a", "nope", "a"), listOf("UC1"))
        assertEquals(2, placed.changed)
        assertEquals(listOf("nope"), placed.notTaken)
        assertEquals(
            """{"topic_id":"t_1","youtube_ids":["a","nope"],"channel_ids":["UC1"]}""",
            sent().second,
        )

        answer("""{"topic":null,"changed":1,"not_taken":[]}""")
        assertNull(api.place(null, listOf("a")).topic)
        assertEquals("""{"topic_id":null,"youtube_ids":["a"],"channel_ids":[]}""", sent().second)
    }

    @Test
    fun aNameThatsTaken() = runBlocking {
        answer("""{"error":"There's a topic named that","code":"name_taken"}""", code = 409)
        val refused = assertFailsWith<CoordinatorApiException> { api.makeTopic("woodworking") }
        assertEquals(CoordinatorApi.NAME_TAKEN, refused.errorCode)
    }

    @Test
    fun theEventSaysWhatChanged() {
        val event =
            Json.decodeFromString(
                CoordinatorEvent.serializer(),
                """{"id":7,"type":"topics_changed","data":{"what":"videos",
                "topic_ids":["unsorted"],"youtube_ids":["a"],"channel_ids":["UC1"],
                "device":null}}""",
            )
        assertEquals(CoordinatorTopicsEvent.VIDEOS, event.topicsChange?.what)
        assertEquals(listOf("unsorted"), event.topicsChange?.topicIds)
        assertNull(event.topicsChange?.device)
    }
}
