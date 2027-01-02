package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaUnavailableReason
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorApiTest {
    private lateinit var server: MockWebServer
    private lateinit var api: CoordinatorApi

    @BeforeTest
    fun start() {
        server = MockWebServer()
        server.start()
        api =
            CoordinatorApi(
                object : CoordinatorConfig {
                    override val url = server.url("/").toString()
                    override val token = "mc_secret"
                }
            )
    }

    @AfterTest
    fun stop() {
        server.close()
    }

    private fun json(body: String, code: Int = 200) =
        MockResponse.Builder()
            .code(code)
            .addHeader("Content-Type", "application/json")
            .body(body)
            .build()

    private fun stream(body: String) =
        MockResponse.Builder().addHeader("Content-Type", "text/event-stream").body(body).build()

    private val ping =
        """{"name":"media-coordinator","version":"0.5.0","contract":"0.1",
        "features":["devices","events","stream","video_events"],
        "device":{"name":"Pixel","kind":"app","created":"2026-12-02T01:30:00+00:00"}}"""

    @Test
    fun checkSendsTheTokenAndNamesTheDevice() = runBlocking {
        server.enqueue(json(ping))

        val result = api.check(server.url("/").toString(), " mc_typed ")

        assertEquals("Pixel", result.device?.name)
        assertEquals("0.1", result.contract)
        assertTrue(api.has(CoordinatorFeature.STREAM))
        val request = server.takeRequest()
        assertEquals("/api/ping", request.url.encodedPath)
        assertEquals("Bearer mc_typed", request.headers["Authorization"])
    }

    @Test
    fun aRefusedTokenSaysSo() = runBlocking {
        server.enqueue(json("""{"error":"unknown token","code":"bad_token"}""", code = 401))

        val error =
            assertFailsWith<CoordinatorApiException> { api.check(server.url("/").toString(), "x") }

        assertEquals(401, error.code)
        assertEquals(CoordinatorApi.BAD_TOKEN, error.errorCode)
    }

    @Test
    fun anotherServiceIsNotTakenForTheCoordinator() = runBlocking {
        server.enqueue(json("""{"name":"jrwi-archiver","version":"0.15.0"}"""))

        assertFailsWith<java.io.IOException> { api.check(server.url("/").toString(), "x") }
        Unit
    }

    @Test
    fun eventsReadWithTheirVideo() = runBlocking {
        server.enqueue(
            json(
                """{"events":[{"id":7,"type":"video_downloaded","at":"2026-12-02T01:31:12+00:00",
                "data":{"youtube_id":"abc","title":"A video","channel":"A channel"}},
                {"id":8,"type":"something_new","data":{}}],"last_id":8,"gap":true}"""
            )
        )

        val page = api.getEvents(after = 6, limit = 50)

        assertEquals(listOf(7L, 8L), page.events.map { it.id })
        assertEquals(8L, page.lastId)
        assertTrue(page.gap)
        assertEquals("abc", page.events[0].video?.youtubeId)
        assertNull(page.events[1].video)
        val request = server.takeRequest()
        assertEquals("6", request.url.queryParameter("after"))
        assertEquals("50", request.url.queryParameter("limit"))
    }

    @Test
    fun followPicksUpWhereTheStreamLeftOff() = runBlocking {
        server.enqueue(
            stream(
                "retry: 3000\n\nevent: ready\ndata: {\"last_id\": 4}\n\n" +
                    "id: 5\nevent: video_found\n" +
                    "data: {\"id\": 5, \"type\": \"video_found\", \"data\": {\"youtube_id\": \"a\"}}\n\n"
            )
        )
        server.enqueue(
            stream(
                "event: ready\ndata: {\"last_id\": 6}\n\n" +
                    ": keep-alive\n\n" +
                    "id: 6\nevent: video_downloaded\n" +
                    "data: {\"id\": 6, \"type\": \"video_downloaded\", \"data\": {\"youtube_id\": \"a\"}}\n\n"
            )
        )

        val updates = withTimeout(20_000) { api.follow().take(4).toList() }

        assertEquals(CoordinatorUpdate.Ready(4, gap = false), updates[0])
        assertEquals(5L, (updates[1] as CoordinatorUpdate.Event).event.id)
        assertEquals(CoordinatorUpdate.Ready(6, gap = false), updates[2])
        assertEquals("video_downloaded", (updates[3] as CoordinatorUpdate.Event).event.type)
        val first = server.takeRequest()
        assertEquals("/api/stream", first.url.encodedPath)
        assertEquals("Bearer mc_secret", first.headers["Authorization"])
        assertNull(first.headers["Last-Event-ID"])
        assertEquals("5", server.takeRequest().headers["Last-Event-ID"])
    }

    @Test
    fun followStopsWhenTheTokenIsTakenBack() = runBlocking {
        server.enqueue(json("""{"error":"unknown token","code":"bad_token"}""", code = 401))

        val error =
            assertFailsWith<CoordinatorApiException> {
                withTimeout(20_000) { api.follow(after = 3).toList() }
            }
        assertEquals(CoordinatorApi.BAD_TOKEN, error.errorCode)
    }

    @Test
    fun retriesWaitLongerUpToAMinute() {
        assertEquals(2_000L, dev.jdtech.jellyfin.sse.sseRetryDelay(1))
        assertEquals(4_000L, dev.jdtech.jellyfin.sse.sseRetryDelay(2))
        assertEquals(60_000L, dev.jdtech.jellyfin.sse.sseRetryDelay(10))
    }

    @Test
    fun phaseOneEventsReadWithTheirData() = runBlocking {
        server.enqueue(
            json(
                """{"events":[
                {"id":10,"type":"ta_blocked","data":{"task_id":"t1","name":"download_pending",
                "label":"The download queue","date_done":"2026-12-02T08:00:00+00:00","message":"YouTube bot detection, abort!"}},
                {"id":11,"type":"channel_subscribed","data":{"channel_id":"UC1","channel":"A channel"}},
                {"id":12,"type":"jellyfin_item_added","data":{"jellyfin_id":"abc","name":"Pilot","type":"Episode",
                "series":"A show","season":1,"episode":1,"provider_ids":{"Tvdb":"123"}}}],"last_id":12}"""
            )
        )

        val events = api.getEvents(after = 9).events

        assertEquals("download_pending", events[0].taBlocked?.name)
        assertNull(events[0].channel)
        assertEquals("UC1", events[1].channel?.channelId)
        val item = events[2].jellyfinItem
        assertEquals("abc", item?.jellyfinId)
        assertEquals(1, item?.episode)
        assertEquals("123", item?.providerIds?.get("Tvdb"))
    }

    @Test
    fun freshFeaturesAskAgain() = runBlocking {
        server.enqueue(json(ping))
        server.enqueue(json(ping.replace(",\"stream\"", "")))

        assertTrue(api.has(CoordinatorFeature.STREAM))
        assertTrue(api.has(CoordinatorFeature.STREAM))
        assertEquals(false, api.has(CoordinatorFeature.STREAM, fresh = true))
        assertEquals(2, server.requestCount)
    }

    @Test
    fun linksArePostedAndRead() = runBlocking {
        server.enqueue(
            json(
                """{"links":[{"for":{"youtube_id":"JRWI136ytAA"},"youtube_id":"JRWI136ytAA",
                "tubearchivist":{"youtube_id":"JRWI136ytAA","channel_id":"UC1","thumb_url":"/cache/videos/J/JRWI136ytAA.jpg"},
                "jellyfin":[{"id":"8f2c","type":"Episode","name":"Ep","series_id":"s1","source":"tubearchivist","youtube_id":"JRWI136ytAA","jrwi_post":null},
                {"id":"a1b9","type":"Episode","source":"jrwi","youtube_id":null,"jrwi_post":300}],
                "jrwi":{"item_id":300,"show":"riptide","title":"T","posts":[{"post_id":298,"version":"audio","youtube_id":null,"archived":false,"handed_over":false},
                {"post_id":301,"version":"youtube","youtube_id":"JRWI136ytAA","archived":false,"handed_over":false}]}},
                {"for":{"jrwi_post":5},"youtube_id":null,"tubearchivist":null,"jellyfin":[],"jrwi":null}],
                "indexed":{"jellyfin":"2026-12-02T08:40:00+00:00","jrwi":null}}"""
            )
        )

        val answer = api.getLinks(youtubeIds = listOf("JRWI136ytAA"), jrwiPosts = listOf(5))

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/api/links", request.url.encodedPath)
        assertEquals("Bearer mc_secret", request.headers["Authorization"])
        val body = request.body?.utf8() ?: ""
        assertTrue("\"youtube_ids\":[\"JRWI136ytAA\"]" in body, body)
        assertTrue("\"jrwi_posts\":[5]" in body, body)
        val link = answer.links[0]
        assertEquals("UC1", link.tubearchivist?.channelId)
        assertEquals("/cache/videos/J/JRWI136ytAA.jpg", link.tubearchivist?.thumbUrl)
        assertEquals("8f2c", link.jellyfinFromTa?.id)
        assertEquals(300L, link.jellyfinFromJrwi?.jrwiPost)
        assertEquals(2, link.jrwi?.posts?.size)
        assertEquals(5L, answer.links[1].asked.jrwiPost)
        assertTrue(answer.links[1].isEmpty)
        assertNull(answer.indexed.jrwi)
    }

    @Test
    fun manyLinksAreAskedInParts() = runBlocking {
        server.enqueue(json("""{"links":[],"indexed":{}}"""))
        server.enqueue(json("""{"links":[],"indexed":{"jellyfin":"x"}}"""))

        val answer =
            api.getLinks(youtubeIds = List(90) { "y$it" }, jellyfinIds = List(20) { "j$it" })

        assertEquals(2, server.requestCount)
        server.takeRequest()
        val second = server.takeRequest().body?.utf8() ?: ""
        assertTrue("\"youtube_ids\":[]" in second || "youtube_ids" !in second, second)
        assertTrue("\"j10\"" in second && "\"j19\"" in second && "\"j9\"" !in second, second)
        assertEquals("x", answer.indexed.jellyfin)
    }

    @Test
    fun pushIsRegisteredWithItsKeys() = runBlocking {
        server.enqueue(
            json(
                """{"push":{"endpoint":"https://ntfy.sh/up1?up=1","types":["video_downloaded"],
                "last_sent":null,"last_error":null},"types":["video_found","video_downloaded"]}"""
            )
        )

        val state = api.registerPush("https://ntfy.sh/up1?up=1", "BCVx", "BTBZ")

        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        val body = request.body?.utf8() ?: ""
        assertTrue("\"p256dh\":\"BCVx\"" in body && "\"auth\":\"BTBZ\"" in body, body)
        assertTrue("types" !in body, body)
        assertEquals("https://ntfy.sh/up1?up=1", state.push?.endpoint)
        assertEquals(2, state.types.size)
    }

    @Test
    fun pushTestFailureCarriesItsCode() = runBlocking {
        server.enqueue(json("""{"error":"ntfy answered 403","code":"push_failed"}""", code = 502))

        val error = assertFailsWith<CoordinatorApiException> { api.testPush() }

        assertEquals(CoordinatorApi.PUSH_FAILED, error.errorCode)
        assertTrue("403" in (error.message ?: ""))
    }

    @Test
    fun pushMessagesAreRead() {
        val test = api.readPushMessage("""{"id":null,"type":"push_test","at":"x"}""".toByteArray())
        assertEquals(CoordinatorPushMessage.Test, test)

        val event =
            api.readPushMessage(
                """{"id":7,"type":"ta_blocked","at":"x","cut":true,
                "data":{"task_id":"t","name":"download_pending"}}"""
                    .toByteArray()
            ) as CoordinatorPushMessage.Event
        assertEquals(7L, event.event.id)
        assertTrue(event.event.cut)
        assertEquals("download_pending", event.event.taBlocked?.name)

        assertNull(api.readPushMessage("not json".toByteArray()))
    }

    @Test
    fun removedVideosAreRead() = runBlocking {
        server.enqueue(
            json(
                """{"videos":[{"youtube_id":"gone1","title":"Gone","active":false,
                "published":"2026-12-01T10:00:00+00:00","channel":{"channel_id":"UC1","channel_name":"Ch"},
                "player":{"watched":true,"position":0}}],
                "total":41,"page":2,"page_size":25,"more":false,"indexed":"2026-12-15T14:02:11+00:00"}"""
            )
        )

        val page = api.getRemoved(page = 2, size = 25)

        val request = server.takeRequest()
        assertEquals("/api/removed", request.url.encodedPath)
        assertEquals("2", request.url.queryParameter("page"))
        assertEquals("25", request.url.queryParameter("size"))
        assertEquals("gone1", page.videos[0].youtubeId)
        assertEquals(41, page.total)
        assertEquals(false, page.more)
        assertEquals("2026-12-15T14:02:11+00:00", page.indexed)
        // From a coordinator before v0.24
        assertNull(page.videos[0].unavailable)
        assertEquals(0, page.checking)
    }

    @Test
    fun membersOnlyApart() = runBlocking {
        server.enqueue(
            json(
                """{"videos":[],"total":36,"page":1,"page_size":1,"more":true,"indexed":"x","counts":{
                "removed":{"videos":24,"media_size":25769803776,"duration":91840.5},
                "account_terminated":{"videos":3,"media_size":3221225472,"duration":11520.0},
                "private":{"videos":9,"media_size":9663676416,"duration":33900},
                "members_only":{"videos":5,"media_size":5368709120,"duration":18060.0}}}"""
            )
        )

        val page = api.getRemoved(size = 1, kind = CoordinatorRemovedKind.UNAVAILABLE)

        assertEquals("unavailable", server.takeRequest().url.queryParameter("kind"))
        assertEquals(36, page.unavailable.videos)
        assertEquals(38654705664, page.unavailable.mediaSize)
        assertEquals(137260.5, page.unavailable.duration)
        assertEquals(5, page.membersOnly.videos)
        // From a coordinator before v0.28
        assertEquals(0, CoordinatorRemoved().unavailable.videos)
        assertEquals(0, CoordinatorRemoved().membersOnly.videos)
    }

    @Test
    fun removedVideosHaveTheirReason() = runBlocking {
        server.enqueue(
            json(
                """{"videos":[
                {"youtube_id":"v1","active":false,"unavailable":{"reason":"private",
                "words":"This is a private video.","since":"2026-12-28T12:00:00+00:00",
                "checked":"2026-12-29T12:01:00+00:00"}},
                {"youtube_id":"v2","active":false,"unavailable":{"reason":"members_only","words":null}},
                {"youtube_id":"v3","active":false,"unavailable":{"reason":"account_terminated"}},
                {"youtube_id":"v4","active":false,"unavailable":{"reason":"something_new"}}],
                "total":4,"checking":63,"page":1,"page_size":25,"more":false,"indexed":"x"}"""
            )
        )

        val page = api.getRemoved()

        assertEquals(
            listOf(
                TaUnavailableReason.PRIVATE,
                TaUnavailableReason.MEMBERS_ONLY,
                TaUnavailableReason.ACCOUNT_TERMINATED,
                TaUnavailableReason.REMOVED,
            ),
            page.videos.map { it.unavailable?.why },
        )
        assertEquals("This is a private video.", page.videos[0].unavailable?.words)
        assertEquals(63, page.checking)
    }

    @Test
    fun watchLaterIsReadAndCountedAgain() = runBlocking {
        server.enqueue(
            json(
                """{"playlist_id":"PLwl","name":"Watch Later","total":12,"unwatched":3,
                "checked":"2026-12-15T14:03:00+00:00"}"""
            )
        )
        server.enqueue(
            json("""{"playlist_id":"PLwl","name":"Watch Later","total":13,"unwatched":4}""")
        )

        val first = api.getWatchLater()
        val second = api.watchLaterChanged()

        assertEquals("/api/watch-later", server.takeRequest().url.encodedPath)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/api/watch-later/changed", post.url.encodedPath)
        assertEquals("PLwl", first.playlistId)
        assertEquals(3, first.unwatched)
        assertEquals(4, second.unwatched)
        assertNull(second.checked)
    }

    @Test
    fun featuredChannelsAreAskedWithASeed() = runBlocking {
        server.enqueue(
            json(
                """{"channels":[{"channel":{"channel_id":"UC1","channel_name":"Ch"},
                "videos":[{"youtube_id":"v1","title":"V"}]}],"seed":"2026-12-15"}"""
            )
        )

        val featured = api.getFeaturedChannels(count = 6, videos = 10, seed = "2026-12-15")

        val request = server.takeRequest()
        assertEquals("/api/channels/featured", request.url.encodedPath)
        assertEquals("6", request.url.queryParameter("count"))
        assertEquals("2026-12-15", request.url.queryParameter("seed"))
        assertEquals("UC1", featured.channels[0].channel.id)
        assertEquals("v1", featured.channels[0].videos[0].youtubeId)
    }

    @Test
    fun listEventsAreRead() {
        val removed =
            api.readPushMessage(
                """{"id":9,"type":"video_removed","at":"x",
                "data":{"youtube_id":"gone1","title":"Gone","channel_id":"UC1","channel":"Ch"}}"""
                    .toByteArray()
            ) as CoordinatorPushMessage.Event
        assertEquals("gone1", removed.event.removed?.youtubeId)
        assertEquals(TaUnavailableReason.REMOVED, removed.event.removed?.why)
        // Not a download, though its name starts with video_
        assertNull(removed.event.video)

        val private =
            api.readPushMessage(
                """{"id":11,"type":"video_removed","at":"x",
                "data":{"youtube_id":"v1","reason":"private","words":"This is a private video."}}"""
                    .toByteArray()
            ) as CoordinatorPushMessage.Event
        assertEquals(TaUnavailableReason.PRIVATE, private.event.removed?.why)
        assertNull(private.event.removed?.was)

        val watchLater =
            api.readPushMessage(
                """{"id":10,"type":"watch_later_changed","at":"x",
                "data":{"playlist_id":"PLwl","name":"Watch Later","total":5,"unwatched":2}}"""
                    .toByteArray()
            ) as CoordinatorPushMessage.Event
        assertEquals(2, watchLater.event.watchLater?.unwatched)
    }
}
