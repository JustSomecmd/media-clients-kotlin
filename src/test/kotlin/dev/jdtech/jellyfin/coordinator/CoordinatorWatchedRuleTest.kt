package dev.jdtech.jellyfin.coordinator

import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer

class CoordinatorWatchedRuleTest {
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

    private fun ping(rule: String?) =
        MockResponse.Builder()
            .body(
                """{"name":"media-coordinator","version":"0.20.0","contract":"0.15",
                "features":["progress"${if (rule != null) ",\"watched_rule\"" else ""}],
                "progress_writes":"on"${rule?.let { ",\"watched_rule\":$it" } ?: ""}}"""
            )
            .build()

    @Test
    fun fromThePing() = runBlocking {
        server.enqueue(ping("""{"left_seconds":60.0,"short_percent":10.0}"""))
        val rule = api.watchedRule()!!
        assertEquals(60.0, rule.leftSeconds)
        assertEquals(10.0, rule.shortPercent)
    }

    @Test
    fun olderCoordinator() = runBlocking {
        server.enqueue(ping(null))
        assertNull(api.watchedRule())
    }

    @Test
    fun get() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"left_seconds":120.0,"short_percent":5.0,"source":"saved",
                    "updated":"2026-12-21T10:00:00+00:00","device":"the archive"}"""
                )
                .build()
        )
        val rule = api.getWatchedRule()
        assertEquals("/api/watched-rule", server.takeRequest().url.encodedPath)
        assertEquals("saved", rule.source)
        assertEquals("the archive", rule.device)
    }

    @Test
    fun setKeepsItInThePing() = runBlocking {
        server.enqueue(ping("""{"left_seconds":120.0,"short_percent":5.0}"""))
        api.watchedRule()
        server.takeRequest()
        server.enqueue(
            MockResponse.Builder()
                .body(
                    """{"left_seconds":60.0,"short_percent":5.0,"source":"saved",
                    "device":"Pixel"}"""
                )
                .build()
        )
        api.setWatchedRule(leftSeconds = 60.0)
        val request = server.takeRequest()
        assertEquals("PUT", request.method)
        assertEquals("""{"left_seconds":60.0}""", request.body?.utf8())
        assertEquals(60.0, api.watchedRule()!!.leftSeconds)
    }

    @Test
    fun isWatched() {
        val rule = CoordinatorWatchedRule(leftSeconds = 120.0, shortPercent = 5.0)
        // An hour: two minutes left
        assertFalse(rule.isWatched(3_479_000, 3_600_000))
        assertTrue(rule.isWatched(3_480_000, 3_600_000))
        // Ten minutes: 5% is 30 seconds
        assertFalse(rule.isWatched(569_000, 600_000))
        assertTrue(rule.isWatched(570_000, 600_000))
        // 0: within a second of the end
        val end = CoordinatorWatchedRule(leftSeconds = 0.0, shortPercent = 5.0)
        assertFalse(end.isWatched(598_000, 600_000))
        assertTrue(end.isWatched(599_000, 600_000))
        assertFalse(rule.isWatched(0, 0))
    }
}
