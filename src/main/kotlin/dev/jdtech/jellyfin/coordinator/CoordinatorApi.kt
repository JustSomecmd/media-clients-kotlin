package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.net.offlineGate
import dev.jdtech.jellyfin.sse.SseMessage
import dev.jdtech.jellyfin.sse.sseMessages
import dev.jdtech.jellyfin.sse.sseRetryDelay
import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSession
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * A request to the coordinator that came back with an error status. [errorCode] is the contract's
 * `code`, such as `bad_token`, for an app to act on; the message is for people.
 */
class CoordinatorApiException(val code: Int, val errorCode: String?, message: String) :
    IOException(message)

/**
 * Where the media coordinator is and the device token to reach it with, read each time they're
 * needed so a change in settings applies right away.
 */
interface CoordinatorConfig {
    val url: String?
    val token: String?

    /**
     * False in the app's offline mode: then every request fails with
     * [dev.jdtech.jellyfin.net.OfflineModeException] before it's sent.
     */
    val online: Boolean
        get() = true
}

/**
 * Talks to the media coordinator (JustSomecmd/media-coordinator), which keeps what Tubedroid and
 * Winchivist share apart from JRWI: TubeArchivist's downloads and, in later phases, links between
 * the servers, progress and lists. Contract v0.6: the ping, events, the live stream, links,
 * UnifiedPush, and progress with the comparison of the apps' own writes.
 */
class CoordinatorApi(private val config: CoordinatorConfig) {
    private val client =
        OkHttpClient.Builder()
            .addInterceptor(offlineGate { config.online })
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

    // A playlist read for the first time, or a change the coordinator waits 20 seconds for
    private val patientClient = client.newBuilder().readTimeout(60, TimeUnit.SECONDS).build()

    // The stream sends a keep-alive every 15 seconds, so 45 quiet seconds means it's gone
    private val streamClient = client.newBuilder().readTimeout(45, TimeUnit.SECONDS).build()

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
    }

    /** The server address without a trailing slash, or null when it isn't set up. */
    val baseUrl: String?
        get() = config.url?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }

    val token: String?
        get() = config.token?.trim()?.takeIf { it.isNotEmpty() }

    /** False in offline mode, when no request is sent. */
    val isOnline: Boolean
        get() = config.online

    val isConfigured: Boolean
        get() = baseUrl != null && token != null

    // Connection

    /**
     * Checks an address and token before they're saved, in one request: the ping with the token,
     * whose `device` names the token's device. A wrong token throws with `bad_token`.
     */
    suspend fun check(url: String, token: String): CoordinatorPing {
        val base = url.trim().trimEnd('/')
        val pingUrl =
            "$base/api/ping".toHttpUrlOrNull() ?: throw IllegalArgumentException("Invalid address")
        val ping =
            json.decodeFromString(
                CoordinatorPing.serializer(),
                execute(request(pingUrl, token.trim())),
            )
        if (ping.name != null && ping.name != NAME) {
            throw IOException("That address answers as ${ping.name}, not the media coordinator")
        }
        pingCache = Triple(base, ping, System.currentTimeMillis())
        return ping
    }

    /** What the coordinator is and has, and whose the token is. */
    suspend fun getPing(): CoordinatorPing {
        val ping = json.decodeFromString(CoordinatorPing.serializer(), get(url("api/ping")))
        baseUrl?.let { pingCache = Triple(it, ping, System.currentTimeMillis()) }
        return ping
    }

    // Its address, its last ping and when it was read
    @Volatile private var pingCache: Triple<String, CoordinatorPing, Long>? = null

    /**
     * The coordinator's optional parts, as [CoordinatorFeature] names: read once, and again after
     * 15 minutes, for another address, or with [fresh]. Some come and go with the coordinator's own
     * connections (TubeArchivist, Jellyfin), so an app that stops doing something itself because
     * one is listed asks again now and then. Empty when it isn't set up or can't be reached, so an
     * app then does as it would without a coordinator.
     */
    suspend fun features(fresh: Boolean = false): Set<String> =
        cachedPing(fresh)?.features?.toSet() ?: emptySet()

    suspend fun has(feature: String, fresh: Boolean = false): Boolean = feature in features(fresh)

    /**
     * This device's name on the coordinator, which its events give for what the device did. Read
     * with the ping, as [features] are; null when it can't be reached.
     */
    suspend fun deviceName(): String? = cachedPing(fresh = false)?.device?.name

    /**
     * Whether the coordinator writes progress itself (v0.4): a [CoordinatorProgressWrites] name, or
     * null when it has no [CoordinatorFeature.PROGRESS] or can't be reached. Read with the ping, as
     * [features] is, and changed at once when [follow] sees a `progress_writes_changed` event. Apps
     * go on writing progress themselves unless it's [CoordinatorProgressWrites.ON]; an app should
     * ask with [fresh] as each player opens.
     */
    suspend fun progressWrites(fresh: Boolean = false): String? {
        val ping = cachedPing(fresh) ?: return null
        if (CoordinatorFeature.PROGRESS !in ping.features) return null
        return ping.progressWrites ?: CoordinatorProgressWrites.LOG
    }

    /**
     * Whether the coordinator writes progress itself, so the app doesn't (see [progressWrites]).
     */
    suspend fun writesProgress(fresh: Boolean = false): Boolean =
        progressWrites(fresh) == CoordinatorProgressWrites.ON

    /**
     * The coordinator's rule for when TubeArchivist videos count as watched (v0.15), from the ping
     * as [features] is read, and changed at once when [follow] sees a `watched_rule_changed` event.
     * Null when it has no [CoordinatorFeature.WATCHED_RULE] or can't be reached.
     */
    suspend fun watchedRule(fresh: Boolean = false): CoordinatorWatchedRule? {
        val ping = cachedPing(fresh) ?: return null
        if (CoordinatorFeature.WATCHED_RULE !in ping.features) return null
        return ping.watchedRule ?: CoordinatorWatchedRule()
    }

    /**
     * TubeArchivist's VPN (`GET /api/vpn`, v0.16): its state, address and last new server. Asks
     * gluetun, so it can take a moment. Needs [CoordinatorFeature.VPN_SWITCH].
     */
    suspend fun getVpn(): CoordinatorVpn =
        json.decodeFromString(CoordinatorVpn.serializer(), get(url("api/vpn")))

    /**
     * Has TubeArchivist's VPN pick a new server (`POST /api/vpn/switch`, v0.16). It takes some
     * seconds, up to about a minute and a half; [getVpn] says `switching` meanwhile, and a
     * `vpn_server_changed` event follows. Returns false when one was already under way.
     */
    suspend fun switchVpn(): Boolean =
        try {
            send("POST", url("api/vpn/switch"), "{}")
            true
        } catch (e: CoordinatorApiException) {
            if (e.code == CONFLICT && e.errorCode == BUSY) false else throw e
        }

    /** The coordinator's watched rule with who changed it last and when (`GET`, v0.15). */
    suspend fun getWatchedRule(): CoordinatorWatchedRule =
        json.decodeFromString(CoordinatorWatchedRule.serializer(), get(url("api/watched-rule")))

    /**
     * Changes the coordinator's watched rule (`PUT /api/watched-rule`, v0.15): either number or
     * both, one left null keeping its value. [leftSeconds] 0 to 3600, [shortPercent] 0 to 50. It
     * applies to saves from then on. Returns the rule as saved, which also goes in the kept ping.
     */
    suspend fun setWatchedRule(
        leftSeconds: Double? = null,
        shortPercent: Double? = null,
    ): CoordinatorWatchedRule {
        val body = buildJsonObject {
            leftSeconds?.let { put("left_seconds", JsonPrimitive(it)) }
            shortPercent?.let { put("short_percent", JsonPrimitive(it)) }
        }
        val rule =
            json.decodeFromString(
                CoordinatorWatchedRule.serializer(),
                send("PUT", url("api/watched-rule"), body.toString()),
            )
        keepRule(rule)
        return rule
    }

    private fun keepRule(rule: CoordinatorWatchedRule) {
        val base = baseUrl ?: return
        pingCache?.let { (url, ping, at) ->
            if (url == base) pingCache = Triple(url, ping.copy(watchedRule = rule), at)
        }
    }

    private suspend fun cachedPing(fresh: Boolean): CoordinatorPing? {
        val base = baseUrl ?: return null
        val now = System.currentTimeMillis()
        pingCache?.let { (url, ping, at) ->
            if (!fresh && url == base && now - at < FEATURES_KEPT_MS) return ping
        }
        return try {
            getPing()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    // A progress_writes_changed or watched_rule_changed event changes the kept ping at once, so
    // no app waits for its next ping to stop or take up its own writes, or for the new rule
    private fun noteEvent(event: CoordinatorEvent) {
        event.watchedRuleChange?.let { keepRule(it) }
        val to = event.progressWritesChange?.to ?: return
        val base = baseUrl ?: return
        pingCache?.let { (url, ping, at) ->
            if (url == base) pingCache = Triple(url, ping.copy(progressWrites = to), at)
        }
    }

    // Events

    /**
     * Events after the event [after], oldest first, at most [limit] (up to 500); without [after],
     * the newest [limit].
     */
    suspend fun getEvents(after: Long? = null, limit: Int? = null): CoordinatorEvents =
        json.decodeFromString(
            CoordinatorEvents.serializer(),
            get(
                url("api/events") {
                    after?.let { addQueryParameter("after", it.toString()) }
                    limit?.let { addQueryParameter("limit", it.toString()) }
                }
            ),
        )

    /**
     * Follows the coordinator's events while collected: the live stream, picked up again with
     * `Last-Event-ID` whenever it ends or drops, so each event comes once and in order. Starts
     * after the event [after], or from now when null. When the stream can't be held (16 already
     * open), it asks for events every half minute for a while and then tries the stream again.
     *
     * Ends with a [CoordinatorApiException] when the token is refused (taken back, say); other
     * failures are retried, waiting longer each time up to a minute.
     */
    fun follow(after: Long? = null): Flow<CoordinatorUpdate> = flow {
        var last = after
        var failures = 0
        while (true) {
            var failed = false
            try {
                streamOnce(last).collect { message ->
                    if (message.type == "ready") {
                        val ready =
                            try {
                                json.decodeFromString(CoordinatorReady.serializer(), message.data)
                            } catch (_: Exception) {
                                CoordinatorReady()
                            }
                        if (last == null) last = ready.lastId
                        failures = 0
                        emit(CoordinatorUpdate.Ready(ready.lastId, ready.gap))
                    } else if (message.type == PROGRESS_MESSAGE) {
                        // Not an event: no ID, and not sent again after a reconnection
                        val progress =
                            try {
                                json.decodeFromString(
                                    CoordinatorProgress.serializer(),
                                    message.data,
                                )
                            } catch (_: Exception) {
                                null
                            }
                        if (progress != null) emit(CoordinatorUpdate.Progress(progress))
                    } else {
                        val event =
                            try {
                                json.decodeFromString(CoordinatorEvent.serializer(), message.data)
                            } catch (_: Exception) {
                                null
                            }
                        val seen = last
                        if (event != null && (seen == null || event.id > seen)) {
                            last = event.id
                            noteEvent(event)
                            emit(CoordinatorUpdate.Event(event))
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: CoordinatorApiException) {
                if (e.code == 401 || e.code == 403) throw e
                if (e.errorCode == TOO_MANY_STREAMS) {
                    emit(CoordinatorUpdate.Polling)
                    last = poll(last)
                    continue
                }
                failed = true
            } catch (_: IOException) {
                failed = true
            }
            if (failed) failures++
            // A stream that ended as planned (every 10 minutes) is picked up again at once
            delay(if (failed) sseRetryDelay(failures) else RECONNECT_MS)
        }
    }

    // Asks for events every half minute for a while, as the contract has apps do without a stream
    private suspend fun FlowCollector<CoordinatorUpdate>.poll(start: Long?): Long? {
        var last = start
        repeat(POLL_ROUNDS) {
            delay(POLL_MS)
            val page =
                try {
                    getEvents(after = last, limit = 500)
                } catch (e: CoordinatorApiException) {
                    if (e.code == 401 || e.code == 403) throw e
                    return@repeat
                } catch (_: IOException) {
                    return@repeat
                }
            if (page.gap) emit(CoordinatorUpdate.Ready(page.lastId, gap = true))
            for (event in page.events) {
                val seen = last
                if (seen == null || event.id > seen) {
                    last = event.id
                    noteEvent(event)
                    emit(CoordinatorUpdate.Event(event))
                }
            }
            if (last == null) last = page.lastId
        }
        return last
    }

    // One connection to the stream, ending when the coordinator closes it
    private fun streamOnce(lastEventId: Long?): Flow<SseMessage> {
        val request =
            request(url("api/stream"), token ?: throw IOException(NOT_SET_UP))
                .newBuilder()
                .header("Accept", "text/event-stream")
                .apply { lastEventId?.let { header("Last-Event-ID", it.toString()) } }
                .build()
        return sseMessages(streamClient, request, ::failure)
    }

    // Links (v0.3)

    /**
     * What these videos, Jellyfin items and archiver posts are on the other servers, one link per
     * thing asked in the order asked. More than 100 are asked in turns. Needs
     * [CoordinatorFeature.LINKS].
     */
    suspend fun getLinks(query: CoordinatorLinksQuery): CoordinatorLinks {
        if (query.size == 0) return CoordinatorLinks()
        val all = mutableListOf<CoordinatorLink>()
        var indexed = CoordinatorLinksIndexed()
        for (part in query.chunked(LINKS_PER_REQUEST)) {
            val answer =
                json.decodeFromString(
                    CoordinatorLinks.serializer(),
                    send(
                        "POST",
                        url("api/links"),
                        json.encodeToString(CoordinatorLinksQuery.serializer(), part),
                    ),
                )
            all += answer.links
            indexed = answer.indexed
        }
        return CoordinatorLinks(all, indexed)
    }

    suspend fun getLinks(
        youtubeIds: List<String> = emptyList(),
        jellyfinIds: List<String> = emptyList(),
        jrwiPosts: List<Long> = emptyList(),
    ): CoordinatorLinks = getLinks(CoordinatorLinksQuery(youtubeIds, jellyfinIds, jrwiPosts))

    // Progress (v0.4)

    /**
     * Saves a place in a TubeArchivist video ([youtubeId]) or a Jellyfin item ([jellyfinId]), and
     * gives back what the coordinator keeps after it: an older save ([updatedAt] earlier than
     * what's kept) changes nothing. [finished] true or false decides the watched mark outright;
     * null leaves it to the coordinator's rule. Needs [CoordinatorFeature.PROGRESS].
     */
    suspend fun saveProgress(
        youtubeId: String? = null,
        jellyfinId: String? = null,
        position: Double,
        duration: Double? = null,
        player: String? = null,
        updatedAt: String? = null,
        finished: Boolean? = null,
    ): CoordinatorProgress {
        require((youtubeId == null) != (jellyfinId == null)) {
            "Give a YouTube ID or a Jellyfin ID"
        }
        val save =
            CoordinatorProgressSave(
                youtubeId = youtubeId,
                jellyfinId = jellyfinId,
                position = position,
                duration = duration,
                player = player?.take(PLAYER_MAX),
                updatedAt = updatedAt,
                finished = finished,
            )
        return json.decodeFromString(
            CoordinatorProgress.serializer(),
            send(
                "PUT",
                url("api/progress"),
                json.encodeToString(CoordinatorProgressSave.serializer(), save),
            ),
        )
    }

    /**
     * The places kept for these, one per ID asked, YouTube IDs first, in the order asked; a
     * [CoordinatorProgress.position] of null for one never saved. Asked 100 at a time.
     */
    suspend fun getProgress(
        youtubeIds: List<String> = emptyList(),
        jellyfinIds: List<String> = emptyList(),
    ): List<CoordinatorProgress> {
        val asked = youtubeIds.map { "youtube_id" to it } + jellyfinIds.map { "jellyfin_id" to it }
        val all = mutableListOf<CoordinatorProgress>()
        for (part in asked.chunked(PROGRESS_PER_REQUEST)) {
            val answer =
                json.decodeFromString(
                    CoordinatorProgressList.serializer(),
                    get(
                        url("api/progress") {
                            part.groupBy({ it.first }, { it.second }).forEach { (name, ids) ->
                                // Comma-separated as the contract writes it; the IDs are
                                // letters, digits, - and _ only, so nothing needs escaping
                                addEncodedQueryParameter(
                                    name,
                                    ids.joinToString(",") { id ->
                                        id.filter { it.isLetterOrDigit() || it in "-_" }
                                    },
                                )
                            }
                        }
                    ),
                )
            all += answer.progress
        }
        return all
    }

    /**
     * Every place saved at or after [since] (with a UTC offset), oldest first, up to [limit] (at
     * most 500). Ask again from [CoordinatorProgressPage.nextSince] while it says there's more; the
     * last ones come again, so skip what's held by ID and `updated_at`.
     */
    suspend fun getProgressSince(since: String, limit: Int? = null): CoordinatorProgressPage =
        json.decodeFromString(
            CoordinatorProgressPage.serializer(),
            get(
                url("api/progress") {
                    addQueryParameter("since", since)
                    limit?.let { addQueryParameter("limit", it.toString()) }
                }
            ),
        )

    /**
     * TubeArchivist videos 10 seconds or more in and not finished, last played first (up to 50).
     */
    suspend fun getContinue(limit: Int? = null, video: Boolean = false): List<CoordinatorProgress> =
        json
            .decodeFromString(
                CoordinatorContinue.serializer(),
                get(
                    url("api/continue") {
                        limit?.let { addQueryParameter("limit", it.toString()) }
                        // TubeArchivist's video on each (v0.14, CoordinatorFeature.VIDEO_OBJECTS)
                        if (video) addQueryParameter("video", "1")
                    }
                ),
            )
            .items

    /**
     * Takes these videos off Continue watching, on every device, until they're played again (`POST
     * /api/continue/remove`, v0.25). Their places and marks stay. Safe to send twice, and in parts
     * beyond 500. Returns how many weren't off it yet. Needs [CoordinatorFeature.CONTINUE_REMOVE].
     */
    suspend fun removeFromContinue(youtubeIds: Collection<String>): Int =
        moveInContinue("api/continue/remove", youtubeIds)

    /** Puts videos back that [removeFromContinue] took off, each in its old spot. */
    suspend fun restoreToContinue(youtubeIds: Collection<String>): Int =
        moveInContinue("api/continue/restore", youtubeIds)

    private suspend fun moveInContinue(path: String, youtubeIds: Collection<String>): Int {
        var changed = 0
        for (part in youtubeIds.distinct().chunked(CONTINUE_AT_ONCE)) {
            val body = buildJsonObject {
                put("youtube_ids", JsonArray(part.map { JsonPrimitive(it) }))
            }
            changed +=
                json
                    .decodeFromString(
                        CoordinatorContinueMoved.serializer(),
                        send("POST", url(path), body.toString()),
                    )
                    .changed
        }
        return changed
    }

    /**
     * A page of the videos that can't be watched on YouTube any more, newest published first
     * ([size] up to 100). Needs [CoordinatorFeature.REMOVED_LIST]; while
     * [CoordinatorRemoved.indexed] is null the list hasn't been read whole yet. [kind] keeps it to
     * one of the two, with [CoordinatorFeature.REMOVED_KINDS]; for the counts alone, ask for a
     * [size] of 1.
     */
    suspend fun getRemoved(
        page: Int = 1,
        size: Int? = null,
        kind: CoordinatorRemovedKind? = null,
    ): CoordinatorRemoved =
        json.decodeFromString(
            CoordinatorRemoved.serializer(),
            get(
                url("api/removed") {
                    addQueryParameter("page", page.toString())
                    size?.let { addQueryParameter("size", it.toString()) }
                    kind?.let { addQueryParameter("kind", it.value) }
                }
            ),
        )

    /** Watch Later's playlist and counts. Needs [CoordinatorFeature.WATCH_LATER]. */
    suspend fun getWatchLater(): CoordinatorWatchLater =
        json.decodeFromString(CoordinatorWatchLater.serializer(), get(url("api/watch-later")))

    /**
     * Tells the coordinator the app added a video to Watch Later, took one out or made the
     * playlist, so it counts again now. Returns the new counts.
     */
    suspend fun watchLaterChanged(): CoordinatorWatchLater =
        json.decodeFromString(
            CoordinatorWatchLater.serializer(),
            send("POST", url("api/watch-later/changed"), "{}"),
        )

    /**
     * What was watched on [date] (`YYYY-MM-DD`, the coordinator's own day; null for today), in the
     * order first played, with the days kept (v0.11). Needs [CoordinatorFeature.HISTORY].
     */
    suspend fun getHistory(date: String? = null, video: Boolean = false): CoordinatorHistory =
        json.decodeFromString(
            CoordinatorHistory.serializer(),
            get(
                url("api/history") {
                    date?.let { addQueryParameter("date", it) }
                    // TubeArchivist's video on its videos (v0.14, CoordinatorFeature.VIDEO_OBJECTS)
                    if (video) addQueryParameter("video", "1")
                }
            ),
        )

    /**
     * Tells the coordinator these videos' pages were opened (`POST /api/seen`, v0.12), up to 500 at
     * once, sent in parts beyond that. Safe to send twice. Returns how many weren't seen yet. Needs
     * [CoordinatorFeature.SEEN_VIDEOS].
     */
    suspend fun markSeen(youtubeIds: Collection<String>): Int {
        var new = 0
        for (part in youtubeIds.distinct().chunked(SEEN_AT_ONCE)) {
            val body = buildJsonObject {
                put("youtube_ids", JsonArray(part.map { JsonPrimitive(it) }))
            }
            new +=
                json
                    .decodeFromString(
                        CoordinatorSeenMarked.serializer(),
                        send("POST", url("api/seen"), body.toString()),
                    )
                    .new
        }
        return new
    }

    /**
     * Makes these videos count as unseen again until a device opens their page anew (`POST
     * /api/seen/unseen`, v0.13), up to 500 at once, sent in parts beyond that. Videos TubeArchivist
     * doesn't have are ignored. Returns how many were seen before. Needs
     * [CoordinatorFeature.SEEN_UNMARK].
     */
    suspend fun markUnseen(youtubeIds: Collection<String>): Int {
        var changed = 0
        for (part in youtubeIds.distinct().chunked(SEEN_AT_ONCE)) {
            val body = buildJsonObject {
                put("youtube_ids", JsonArray(part.map { JsonPrimitive(it) }))
            }
            changed +=
                json
                    .decodeFromString(
                        CoordinatorUnseenMarked.serializer(),
                        send("POST", url("api/seen/unseen"), body.toString()),
                    )
                    .changed
        }
        return changed
    }

    /** Every channel's unseen count, in one request (v0.12). */
    suspend fun getSeenChannels(): CoordinatorSeenChannels =
        json.decodeFromString(CoordinatorSeenChannels.serializer(), get(url("api/seen/channels")))

    /** Which of [youtubeIds] are seen (v0.12), up to 500 at once, asked in parts beyond that. */
    suspend fun getSeen(youtubeIds: Collection<String>): CoordinatorSeenVideos {
        val seen = mutableListOf<String>()
        val unseen = mutableListOf<String>()
        for (part in youtubeIds.distinct().chunked(SEEN_AT_ONCE)) {
            val answer =
                json.decodeFromString(
                    CoordinatorSeenVideos.serializer(),
                    get(
                        url("api/seen") { addQueryParameter("youtube_ids", part.joinToString(",")) }
                    ),
                )
            seen += answer.seen
            unseen += answer.unseen
        }
        return CoordinatorSeenVideos(seen, unseen)
    }

    /**
     * The segments of a video that were marked by hand (`GET /api/segments/<video ID>`), by where
     * they start. Needs [CoordinatorFeature.SEGMENTS], as the other three do.
     */
    suspend fun getSegments(youtubeId: String): List<CoordinatorSegment> =
        json
            .decodeFromString(
                CoordinatorVideoSegments.serializer(),
                get(url("api/segments") { addPathSegment(youtubeId) }),
            )
            .segments

    /**
     * The same for many videos, such as those downloaded to the phone, by video ID and only those
     * that have any. Up to 100 at once, asked in parts beyond that.
     */
    suspend fun getSegments(youtubeIds: Collection<String>): Map<String, List<CoordinatorSegment>> =
        youtubeIds
            .distinct()
            .chunked(SEGMENTS_OF_AT_ONCE)
            .flatMap { part ->
                val ids = part.joinToString(",")
                json
                    .decodeFromString(
                        CoordinatorSegmentsOfMany.serializer(),
                        get(url("api/segments") { addQueryParameter("youtube_ids", ids) }),
                    )
                    .videos
            }
            .filter { it.segments.isNotEmpty() }
            .associate { it.youtubeId to it.segments }

    /** Marks [segment] in the video, or changes the one with its ID. Safe to send twice. */
    suspend fun saveSegment(youtubeId: String, segment: CoordinatorSegment): CoordinatorSegment =
        json.decodeFromString(
            CoordinatorSegment.serializer(),
            send(
                "PUT",
                segmentUrl(youtubeId, segment.id),
                buildJsonObject {
                    put("start", JsonPrimitive(segment.start))
                    put("end", JsonPrimitive(segment.end))
                    put("category", JsonPrimitive(segment.category))
                }
                    .toString(),
            ),
        )

    /** Takes a segment away. One that's gone already is fine too. */
    suspend fun deleteSegment(youtubeId: String, segmentId: String) {
        try {
            send("DELETE", segmentUrl(youtubeId, segmentId), null)
        } catch (e: CoordinatorApiException) {
            if (e.code != 404) throw e
        }
    }

    private fun segmentUrl(youtubeId: String, segmentId: String): HttpUrl =
        url("api/segments") {
            addPathSegment(youtubeId)
            addPathSegment(segmentId)
        }

    /**
     * Every channel TubeArchivist has with what its downloaded videos come to (`GET
     * /api/channels/sizes`), ordered by [sort] (`size`, `name`, `videos`, `duration` or, since
     * coordinator 0.14.0, `subscribers`) and [order] (`desc` or `asc`).
     * [CoordinatorFeature.CHANNEL_SIZES].
     */
    suspend fun getChannelSizes(
        sort: String? = null,
        order: String? = null,
    ): CoordinatorChannelSizes =
        json.decodeFromString(
            CoordinatorChannelSizes.serializer(),
            get(
                url("api/channels/sizes") {
                    sort?.let { addQueryParameter("sort", it) }
                    order?.let { addQueryParameter("order", it) }
                }
            ),
        )

    /**
     * Every video ID TubeArchivist holds for the channel [channelId], newest published first, of
     * one [type] (`videos`, `shorts` or `streams`) or all. Needs
     * [CoordinatorFeature.CHANNEL_VIDEOS].
     */
    suspend fun getChannelVideos(
        channelId: String,
        type: String? = null,
    ): CoordinatorChannelVideos =
        json.decodeFromString(
            CoordinatorChannelVideos.serializer(),
            get(
                url("api/channels") {
                    addPathSegment(channelId)
                    addPathSegment("videos")
                    type?.let { addQueryParameter("type", it) }
                }
            ),
        )

    /**
     * Up to [count] channels picked at random (at most 20), each with its newest [videos] (at most
     * 25). The same [seed] picks the same channels, such as the date for one pick a day. Needs
     * [CoordinatorFeature.FEATURED_CHANNELS].
     */
    suspend fun getFeaturedChannels(
        count: Int? = null,
        videos: Int? = null,
        seed: String? = null,
    ): CoordinatorFeatured =
        json.decodeFromString(
            CoordinatorFeatured.serializer(),
            get(
                url("api/channels/featured") {
                    count?.let { addQueryParameter("count", it.toString()) }
                    videos?.let { addQueryParameter("videos", it.toString()) }
                    seed?.let { addQueryParameter("seed", it) }
                }
            ),
        )

    /** The account's shared settings (v0.8). Needs [CoordinatorFeature.SETTINGS]. */
    suspend fun getSettings(): CoordinatorSettings =
        json.decodeFromString(CoordinatorSettings.serializer(), get(url("api/settings")))

    /**
     * Sends changed shared settings (v0.8): each key with its value, JSON null to take one away,
     * and in [updated] when the device made each change (ISO 8601), so an older change sent later
     * doesn't undo a newer one. Keys without a time count as made at [updatedAt], else now. Answers
     * with what's held, and which keys were [CoordinatorSettings.applied] or
     * [CoordinatorSettings.kept]. Needs [CoordinatorFeature.SETTINGS].
     */
    suspend fun changeSettings(
        settings: Map<String, JsonElement>,
        updated: Map<String, String> = emptyMap(),
        updatedAt: String? = null,
    ): CoordinatorSettings {
        val body = buildJsonObject {
            put("settings", JsonObject(settings))
            if (updated.isNotEmpty())
                put("updated", JsonObject(updated.mapValues { JsonPrimitive(it.value) }))
            updatedAt?.let { put("updated_at", JsonPrimitive(it)) }
        }
        return json.decodeFromString(
            CoordinatorSettings.serializer(),
            send("PATCH", url("api/settings"), body.toString()),
        )
    }

    /** The playlists being watched (v0.8). Needs [CoordinatorFeature.PLAYLIST_SESSIONS]. */
    suspend fun getPlaylistSessions(): List<TaPlaylistSession> =
        json
            .decodeFromString(
                CoordinatorPlaylistSessions.serializer(),
                get(url("api/playlist-sessions")),
            )
            .sessions

    /**
     * The playlists being watched, each with the video to carry on with, its number and the
     * playlist's name (v0.18, `video=1`). Needs [CoordinatorFeature.PLAYLIST_SESSION_VIDEOS].
     */
    suspend fun getPlaylistSessionVideos(): List<CoordinatorSessionVideo> {
        val body =
            json.parseToJsonElement(
                get(url("api/playlist-sessions") { addQueryParameter("video", "1") })
            ) as? JsonObject ?: return emptyList()
        val sessions = body["sessions"] as? JsonArray ?: return emptyList()
        return sessions.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val session =
                runCatching { json.decodeFromJsonElement(TaPlaylistSession.serializer(), item) }
                    .getOrNull() ?: return@mapNotNull null
            // A session the coordinator left as it was carries none of the four
            val resolved = "playlist" in item || "video" in item
            fun field(name: String) = item[name]?.takeIf { it !is JsonNull }
            CoordinatorSessionVideo(
                session = session,
                resolved = resolved,
                video =
                    field("video")?.let {
                        runCatching { json.decodeFromJsonElement(TaVideo.serializer(), it) }
                            .getOrNull()
                    },
                number = (field("number") as? JsonPrimitive)?.intOrNull,
                count = (field("count") as? JsonPrimitive)?.intOrNull,
                playlist =
                    field("playlist")?.let {
                        runCatching {
                            json.decodeFromJsonElement(
                                CoordinatorSessionPlaylist.serializer(),
                                it,
                            )
                        }
                            .getOrNull()
                    },
            )
        }
    }

    /**
     * Sends one playlist's note (v0.8), kept when it's newer than the coordinator's. Answers with
     * every note held. Needs [CoordinatorFeature.PLAYLIST_SESSIONS].
     */
    suspend fun savePlaylistSession(session: TaPlaylistSession): CoordinatorPlaylistSessions =
        json.decodeFromString(
            CoordinatorPlaylistSessions.serializer(),
            send(
                "PUT",
                url("api/playlist-sessions") { addPathSegment(session.playlistId) },
                writesJson.encodeToString(TaPlaylistSession.serializer(), session),
            ),
        )

    // TubeArchivist's playlists (v0.19)

    /**
     * Every playlist, or those of one [type] (`regular` or `custom`). Custom ones have their
     * entries; regular ones only say how many they have ([TaPlaylist.videoCount]). Needs
     * [CoordinatorFeature.PLAYLISTS].
     */
    suspend fun getPlaylists(type: String? = null): List<TaPlaylist> =
        json
            .decodeFromString(
                CoordinatorPlaylistList.serializer(),
                execute(
                    request(
                        url("api/playlists") { type?.let { addQueryParameter("type", it) } },
                        token,
                    ),
                    patientClient,
                ),
            )
            .playlists

    /**
     * A playlist with its downloaded videos in order. Throws with [NOT_FOUND] when TubeArchivist
     * doesn't have it, and [TA_ERROR] when it can't be asked. Needs [CoordinatorFeature.PLAYLISTS].
     */
    suspend fun getPlaylist(playlistId: String): CoordinatorPlaylist =
        json.decodeFromString(
            CoordinatorPlaylist.serializer(),
            execute(request(playlistUrl(playlistId), token), patientClient),
        )

    /** Tells the coordinator that the app changed a playlist in TubeArchivist itself. */
    suspend fun playlistChanged(playlistId: String) {
        send("POST", playlistUrl(playlistId, "changed"), "{}")
    }

    /**
     * Makes a playlist of TubeArchivist's own with [youtubeIds] in it in that order. This and the
     * other changes need [CoordinatorFeature.PLAYLIST_EDITS], and may come back
     * [CoordinatorPlaylistChanged.pending].
     */
    suspend fun makePlaylist(
        name: String,
        youtubeIds: List<String> = emptyList(),
    ): CoordinatorPlaylistChanged =
        changePlaylist(
            "POST",
            url("api/playlists"),
            buildJsonObject {
                put("name", JsonPrimitive(name))
                if (youtubeIds.isNotEmpty()) put("youtube_ids", ids(youtubeIds))
            },
        )

    /** Adds the videos that aren't in the playlist yet; those that are stay where they are. */
    suspend fun addToPlaylist(
        playlistId: String,
        youtubeIds: List<String>,
        place: CoordinatorPlaylistPlace = CoordinatorPlaylistPlace.End,
    ): CoordinatorPlaylistChanged =
        changePlaylist(
            "POST",
            playlistUrl(playlistId, "add"),
            buildJsonObject {
                put("youtube_ids", ids(youtubeIds))
                // Left out for the end, and null for the top
                if (place is CoordinatorPlaylistPlace.After) {
                    put("after", JsonPrimitive(place.videoId))
                }
            },
        )

    suspend fun removeFromPlaylist(
        playlistId: String,
        youtubeIds: List<String>,
    ): CoordinatorPlaylistChanged =
        changePlaylist(
            "POST",
            playlistUrl(playlistId, "remove"),
            buildJsonObject { put("youtube_ids", ids(youtubeIds)) },
        )

    /** Moves a video to right after [after] in the playlist, or to the top for null. */
    suspend fun moveInPlaylist(
        playlistId: String,
        youtubeId: String,
        after: String?,
    ): CoordinatorPlaylistChanged =
        changePlaylist(
            "POST",
            playlistUrl(playlistId, "move"),
            buildJsonObject {
                put("youtube_id", JsonPrimitive(youtubeId))
                put("after", JsonPrimitive(after))
            },
        )

    /**
     * Gives the playlist another name, and with it another ID, which its place among the playlists
     * being watched goes along to. Watch Later isn't renamed.
     */
    suspend fun renamePlaylist(playlistId: String, name: String): CoordinatorPlaylistChanged =
        changePlaylist(
            "POST",
            playlistUrl(playlistId, "rename"),
            buildJsonObject { put("name", JsonPrimitive(name)) },
        )

    /** Deletes the playlist from TubeArchivist. Its videos stay. */
    suspend fun deletePlaylist(playlistId: String): CoordinatorPlaylistChanged =
        changePlaylist("DELETE", playlistUrl(playlistId), null)

    private suspend fun changePlaylist(
        method: String,
        url: HttpUrl,
        body: JsonObject?,
    ): CoordinatorPlaylistChanged =
        json.decodeFromString(
            CoordinatorPlaylistChanged.serializer(),
            execute(
                request(url, token)
                    .newBuilder()
                    .method(method, body?.toString()?.toRequestBody(JSON_TYPE))
                    .build(),
                patientClient,
            ),
        )

    private fun playlistUrl(playlistId: String, action: String? = null): HttpUrl =
        url("api/playlists") {
            addPathSegment(playlistId)
            action?.let { addPathSegment(it) }
        }

    // Topics (v0.22)

    /** Every topic in the user's order, with Unsorted. Needs [CoordinatorFeature.TOPICS]. */
    suspend fun getTopics(): CoordinatorTopics =
        json.decodeFromString(CoordinatorTopics.serializer(), get(url("api/topics")))

    /** The topic [topicId], or [CoordinatorTopic.UNSORTED], and the channels put in it whole. */
    suspend fun getTopic(topicId: String): CoordinatorTopicDetails =
        json.decodeFromString(CoordinatorTopicDetails.serializer(), get(topicUrl(topicId)))

    /**
     * A page of a topic's videos, ordered by when they were downloaded or, with [published],
     * published, the newest first or with [oldestFirst] the other way around. [size] goes up
     * to 100.
     */
    suspend fun getTopicVideos(
        topicId: String,
        page: Int = 1,
        size: Int = 25,
        published: Boolean = false,
        oldestFirst: Boolean = false,
    ): CoordinatorTopicVideos {
        val body =
            execute(
                request(
                    topicUrl(topicId, "videos") {
                        addQueryParameter("page", page.toString())
                        addQueryParameter("size", size.toString())
                        topicOrder(published, oldestFirst)
                    },
                    token,
                ),
                patientClient,
            )
        val answer = json.parseToJsonElement(body).jsonObject
        // TubeArchivist's own object with what the coordinator says of it beside its fields
        val videos =
            answer["videos"]
                ?.takeIf { it !is JsonNull }
                ?.jsonArray
                .orEmpty()
                .map { item ->
                    CoordinatorTopicVideo(
                        video = json.decodeFromJsonElement(TaVideo.serializer(), item),
                        topicBy = (item.jsonObject["topic_by"] as? JsonPrimitive)?.contentOrNull,
                        suggested =
                            (item.jsonObject["suggested"] as? JsonObject)?.let {
                                json.decodeFromJsonElement(
                                    CoordinatorTopicSuggestion.serializer(),
                                    it,
                                )
                            },
                    )
                }
        fun number(name: String) = (answer[name] as? JsonPrimitive)?.intOrNull
        return CoordinatorTopicVideos(
            videos = videos,
            page = number("page") ?: page,
            size = number("size") ?: size,
            total = number("total") ?: videos.size,
            indexed = (answer["indexed"] as? JsonPrimitive)?.contentOrNull,
        )
    }

    /** All of a topic's videos by ID, in the order [getTopicVideos] gives them. */
    suspend fun getTopicVideoIds(
        topicId: String,
        published: Boolean = false,
        oldestFirst: Boolean = false,
    ): CoordinatorTopicVideoIds =
        json.decodeFromString(
            CoordinatorTopicVideoIds.serializer(),
            get(
                topicUrl(topicId, "videos") {
                    addQueryParameter("only", "ids")
                    topicOrder(published, oldestFirst)
                }
            ),
        )

    private fun HttpUrl.Builder.topicOrder(published: Boolean, oldestFirst: Boolean) {
        addQueryParameter("sort", if (published) "published" else "downloaded")
        addQueryParameter("order", if (oldestFirst) "asc" else "desc")
    }

    /** Which topics these videos and channels are in, up to 500 of them together. */
    suspend fun getTopicsOf(
        youtubeIds: Collection<String> = emptyList(),
        channelIds: Collection<String> = emptyList(),
    ): CoordinatorTopicsOf =
        json.decodeFromString(
            CoordinatorTopicsOf.serializer(),
            get(
                url("api/topics/of") {
                    if (youtubeIds.isNotEmpty()) {
                        addQueryParameter("youtube_ids", youtubeIds.joinToString(","))
                    }
                    if (channelIds.isNotEmpty()) {
                        addQueryParameter("channel_ids", channelIds.joinToString(","))
                    }
                }
            ),
        )

    /** Makes a topic, last in the order. Throws with [NAME_TAKEN] when there's one named so. */
    suspend fun makeTopic(name: String): CoordinatorTopic =
        changeTopic(
            "POST",
            url("api/topics"),
            buildJsonObject { put("name", JsonPrimitive(name)) },
        )

    /** Gives the topic another name. Its ID stays. */
    suspend fun renameTopic(topicId: String, name: String): CoordinatorTopic =
        changeTopic(
            "PATCH",
            topicUrl(topicId),
            buildJsonObject { put("name", JsonPrimitive(name)) },
        )

    /** Moves the topic to right after [after] in the order, or to the top for null. */
    suspend fun moveTopic(topicId: String, after: String?): CoordinatorTopic =
        changeTopic(
            "PATCH",
            topicUrl(topicId),
            buildJsonObject { put("after", JsonPrimitive(after)) },
        )

    /** Deletes the topic. Its videos stay, and go where the rules put them. */
    suspend fun deleteTopic(topicId: String) {
        send("DELETE", topicUrl(topicId), null)
    }

    /**
     * Puts videos and whole channels in the topic [topicId], out of the one they were in, up to
     * [PLACE_AT_ONCE] together. For null it takes away the place they were given themselves: a
     * video then goes where its channel is. A video TubeArchivist doesn't have yet counts once it
     * does.
     */
    suspend fun place(
        topicId: String?,
        youtubeIds: List<String> = emptyList(),
        channelIds: List<String> = emptyList(),
    ): CoordinatorPlaced =
        json.decodeFromString(
            CoordinatorPlaced.serializer(),
            send(
                "POST",
                url("api/topics/place"),
                buildJsonObject {
                    put("topic_id", JsonPrimitive(topicId))
                    put("youtube_ids", ids(youtubeIds))
                    put("channel_ids", ids(channelIds))
                }
                    .toString(),
            ),
        )

    /** Pins a channel to the Channels tab, or takes the pin away. */
    suspend fun pinChannel(channelId: String, pinned: Boolean): CoordinatorChannelTopic =
        json.decodeFromString(
            CoordinatorChannelTopic.serializer(),
            send(
                "PUT",
                url("api/topics/pins") { addPathSegment(channelId) },
                buildJsonObject { put("pinned", JsonPrimitive(pinned)) }.toString(),
            ),
        )

    /** Sets from how many videos a channel is on the Channels tab by itself; null for never. */
    suspend fun setTopicRule(channelVideos: Int?): CoordinatorTopicRule =
        json
            .decodeFromString(
                CoordinatorTopicRuleAnswer.serializer(),
                send(
                    "PUT",
                    url("api/topics/rule"),
                    buildJsonObject { put("channel_videos", JsonPrimitive(channelVideos)) }
                        .toString(),
                ),
            )
            .rule

    /**
     * Tells the coordinator that the app subscribed or unsubscribed in TubeArchivist, so it reads
     * the channels now rather than within 15 minutes. Needs [CoordinatorFeature.CHANNELS_CHANGED].
     */
    suspend fun channelsChanged() {
        send("POST", url("api/channels/changed"), "{}")
    }

    private suspend fun changeTopic(method: String, url: HttpUrl, body: JsonObject) =
        json
            .decodeFromString(
                CoordinatorTopicAnswer.serializer(),
                send(method, url, body.toString()),
            )
            .topic

    private fun topicUrl(
        topicId: String,
        what: String? = null,
        query: HttpUrl.Builder.() -> Unit = {},
    ): HttpUrl =
        url("api/topics") {
            addPathSegment(topicId)
            what?.let { addPathSegment(it) }
            query()
        }

    private fun ids(youtubeIds: List<String>) =
        JsonArray(youtubeIds.distinct().map { JsonPrimitive(it) })

    // Search (v0.23)

    /**
     * Channels and playlists by name and videos by title, forgiving typos, with at most [channels],
     * [playlists] and [videos] of each, up to 100; 0 leaves a kind out. [videosPage] gives more
     * videos. TubeArchivist isn't asked, so it's quick enough to ask while someone types. Needs
     * [CoordinatorFeature.SEARCH].
     */
    suspend fun search(
        query: String,
        channels: Int = 10,
        playlists: Int = 10,
        videos: Int = 30,
        videosPage: Int = 1,
    ): CoordinatorSearch {
        val body =
            get(
                url("api/search") {
                    addQueryParameter("q", query)
                    addQueryParameter("channels", channels.toString())
                    addQueryParameter("playlists", playlists.toString())
                    addQueryParameter("videos", videos.toString())
                    if (videosPage > 1) addQueryParameter("videos_page", videosPage.toString())
                }
            )
        val answer = json.parseToJsonElement(body).jsonObject
        fun items(kind: String): List<JsonObject> =
            (answer[kind] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        fun near(item: JsonObject) =
            (item["near"] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull() == true
        fun counts(name: String) =
            (answer[name] as? JsonObject)?.let {
                json.decodeFromJsonElement(CoordinatorSearchCounts.serializer(), it)
            } ?: CoordinatorSearchCounts()
        return CoordinatorSearch(
            channels =
                items("channels").map {
                    CoordinatorFound(
                        json.decodeFromJsonElement(CoordinatorChannelSize.serializer(), it),
                        near(it),
                    )
                },
            playlists =
                items("playlists").mapNotNull { item ->
                    (item["playlist"] as? JsonObject)?.let {
                        CoordinatorFound(
                            json.decodeFromJsonElement(TaPlaylist.serializer(), it),
                            near(item),
                        )
                    }
                },
            videos =
                items("videos").map {
                    CoordinatorFound(
                        json.decodeFromJsonElement(TaVideo.serializer(), it),
                        near(it),
                    )
                },
            total = counts("total"),
            exact = counts("exact"),
            indexed = (answer["indexed"] as? JsonPrimitive)?.contentOrNull,
        )
    }

    // The apps' own configurations (v0.23)

    /**
     * Has the coordinator keep this app's whole [config] as a file, unless it's the same as the
     * last. [app] is small letters, figures and `-`; [format] is the app's own number for how
     * [config] is laid out. No token or password may be in it: that throws with [HAS_SECRET], and a
     * coordinator that can't write its files with [CANT_SAVE]. Needs
     * [CoordinatorFeature.CLIENT_CONFIGS].
     */
    suspend fun saveClientConfig(
        app: String,
        appVersion: String?,
        format: Int,
        config: JsonObject,
    ): CoordinatorClientConfigSaved =
        json.decodeFromString(
            CoordinatorClientConfigSaved.serializer(),
            send(
                "PUT",
                url("api/client-configs"),
                buildJsonObject {
                    put("app", JsonPrimitive(app))
                    appVersion?.let { put("app_version", JsonPrimitive(it)) }
                    put("format", JsonPrimitive(format))
                    put("config", config)
                }
                    .toString(),
            ),
        )

    /** Every configuration kept, of every app and device, newest first, without what's in them. */
    suspend fun getClientConfigs(): List<CoordinatorClientConfig> =
        json
            .decodeFromString(
                CoordinatorClientConfigList.serializer(),
                get(url("api/client-configs")),
            )
            .configs

    /** One of them whole, [CoordinatorClientConfig.config] with it. */
    suspend fun getClientConfig(id: String): CoordinatorClientConfig =
        json.decodeFromString(
            CoordinatorClientConfig.serializer(),
            get(url("api/client-configs").newBuilder().addPathSegment(id).build()),
        )

    /**
     * Where the apps reach each server (v0.8), for filling in the servers a new device hasn't set
     * up. Never a token. Needs [CoordinatorFeature.SERVER_ADDRESSES].
     */
    suspend fun getServers(): CoordinatorServers =
        json.decodeFromString(CoordinatorServers.serializer(), get(url("api/servers")))

    /**
     * Sends everything this device has downloaded, its whole list, replacing the last (v0.9): at
     * start and a few seconds after a download is added or deleted. Answers the list as kept, with
     * its time. Needs [CoordinatorFeature.HOLDINGS].
     */
    suspend fun putHoldings(holdings: CoordinatorHoldings): CoordinatorHoldings =
        json.decodeFromString(
            CoordinatorHoldings.serializer(),
            send(
                "PUT",
                url("api/holdings"),
                writesJson.encodeToString(
                    CoordinatorHoldings.serializer(),
                    holdings.copy(updated = null),
                ),
            ),
        )

    /** The list this device last sent (v0.9), for checking. */
    suspend fun getHoldings(): CoordinatorHoldings =
        json.decodeFromString(CoordinatorHoldings.serializer(), get(url("api/holdings")))

    /**
     * The other devices holding each thing asked (v0.9), one answer per thing in order: the YouTube
     * IDs, then the Jellyfin IDs, then the JRWI items, up to 200 in all. Needs
     * [CoordinatorFeature.HOLDINGS].
     */
    suspend fun getHeldElsewhere(
        youtubeIds: List<String> = emptyList(),
        jellyfinIds: List<String> = emptyList(),
        jrwiItems: List<Long> = emptyList(),
    ): List<CoordinatorHeldElsewhere> {
        if (youtubeIds.isEmpty() && jellyfinIds.isEmpty() && jrwiItems.isEmpty()) return emptyList()
        val body =
            writesJson.encodeToString(
                CoordinatorOthersRequest.serializer(),
                CoordinatorOthersRequest(youtubeIds, jellyfinIds, jrwiItems),
            )
        return json
            .decodeFromString(
                CoordinatorHeldElsewhereList.serializer(),
                send("POST", url("api/holdings/others"), body),
            )
            .holdings
    }

    /**
     * Reports progress writes the app made itself, for the coordinator's comparison (v0.6), 200 a
     * request. Returns how many it kept (none while `progress_writes` is `off`). Needs
     * [CoordinatorFeature.PROGRESS_COMPARE].
     */
    suspend fun reportWrites(writes: List<CoordinatorProgressWrite>): Int {
        var kept = 0
        for (part in writes.chunked(WRITES_PER_REQUEST)) {
            val answer =
                send(
                    "POST",
                    url("api/progress/writes"),
                    writesJson.encodeToString(
                        CoordinatorWrites.serializer(),
                        CoordinatorWrites(part.map { it.copy(error = it.error?.take(ERROR_MAX)) }),
                    ),
                )
            kept += json.decodeFromString(CoordinatorWritesKept.serializer(), answer).kept
        }
        return kept
    }

    // Push (v0.3)

    /**
     * Has the coordinator push this device's events to a UnifiedPush [endpoint], encrypted with the
     * registration's [p256dh] public key and [auth] secret (both base64url, as the UnifiedPush
     * connector gives them). [types] left null takes the coordinator's default. Replaces the
     * device's earlier endpoint. Needs [CoordinatorFeature.UNIFIED_PUSH].
     */
    suspend fun registerPush(
        endpoint: String,
        p256dh: String,
        auth: String,
        types: List<String>? = null,
    ): CoordinatorPushState =
        json.decodeFromString(
            CoordinatorPushState.serializer(),
            send(
                "PUT",
                url("api/push"),
                json.encodeToString(
                    CoordinatorPushRegistration.serializer(),
                    CoordinatorPushRegistration(endpoint, p256dh, auth, types),
                ),
            ),
        )

    /** This device's push registration, with [CoordinatorPushState.push] null when it has none. */
    suspend fun getPush(): CoordinatorPushState =
        try {
            json.decodeFromString(CoordinatorPushState.serializer(), get(url("api/push")))
        } catch (e: CoordinatorApiException) {
            if (e.code == 404 && e.errorCode == NOT_FOUND) CoordinatorPushState() else throw e
        }

    /** Stops pushing to this device. Having none already isn't an error. */
    suspend fun deletePush() {
        try {
            send("DELETE", url("api/push"), null)
        } catch (e: CoordinatorApiException) {
            if (e.code != 404) throw e
        }
    }

    /**
     * Has the coordinator push a test message now. Throws with [PUSH_FAILED] and the push server's
     * answer when it couldn't.
     */
    suspend fun testPush() {
        send("POST", url("api/push/test"), "{}")
    }

    /**
     * Reads a push message's decrypted content: an event, or the test. Null for anything else, such
     * as a message from another sender on the same endpoint.
     */
    fun readPushMessage(content: ByteArray): CoordinatorPushMessage? {
        val message =
            try {
                json.parseToJsonElement(content.decodeToString()) as? JsonObject
            } catch (_: Exception) {
                null
            } ?: return null
        val type = (message["type"] as? JsonPrimitive)?.content ?: return null
        if (type == CoordinatorEventType.PUSH_TEST) return CoordinatorPushMessage.Test
        return try {
            CoordinatorPushMessage.Event(
                json.decodeFromJsonElement(CoordinatorEvent.serializer(), message)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun url(path: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl {
        val base = baseUrl ?: throw IOException(NOT_SET_UP)
        val builder =
            "$base/$path".toHttpUrlOrNull()?.newBuilder()
                ?: throw IOException("Invalid media coordinator address")
        builder.query()
        return builder.build()
    }

    private fun request(url: HttpUrl, token: String?): Request =
        Request.Builder()
            .url(url)
            .apply { token?.let { header("Authorization", "Bearer $it") } }
            .build()

    private suspend fun get(url: HttpUrl): String = execute(request(url, token))

    private suspend fun send(method: String, url: HttpUrl, body: String?): String {
        val requestBody = body?.toRequestBody(JSON_TYPE)
        return execute(request(url, token).newBuilder().method(method, requestBody).build())
    }

    private suspend fun execute(request: Request, client: OkHttpClient = this.client): String =
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                val text = response.body.string()
                if (!response.isSuccessful) throw failure(response.code, text)
                text
            }
        }

    private fun failure(code: Int, body: String): CoordinatorApiException {
        val error =
            try {
                json.parseToJsonElement(body) as? JsonObject
            } catch (_: Exception) {
                null
            }
        val errorCode = (error?.get("code") as? JsonPrimitive)?.content
        val detail = (error?.get("error") as? JsonPrimitive)?.content
        val message =
            when {
                errorCode == BAD_TOKEN -> "The coordinator didn't accept the device token"
                errorCode == WRONG_KIND -> "That token is for the feed reader, not an app"
                errorCode == PUSH_FAILED ->
                    "The push server refused the message" + (detail?.let { ": $it" } ?: "")
                detail != null -> detail
                code == 401 || code == 403 -> "The coordinator didn't accept the device token"
                code == 404 -> "The coordinator doesn't have this"
                else -> "The coordinator answered $code"
            }
        return CoordinatorApiException(code, errorCode, message)
    }

    companion object {
        /** The name the coordinator gives in its ping */
        const val NAME = "media-coordinator"
        const val BAD_TOKEN = "bad_token"
        const val WRONG_KIND = "wrong_kind"
        const val TOO_MANY_STREAMS = "too_many_streams"
        const val NOT_FOUND = "not_found"
        /** `POST /api/push/test` couldn't reach the push server (v0.3) */
        const val PUSH_FAILED = "push_failed"
        /** TubeArchivist couldn't be read for a list (v0.7) */
        const val TA_ERROR = "ta_error"
        /** A new VPN server is already being picked (v0.16) */
        const val BUSY = "busy"
        /** Another topic has that name (v0.22) */
        const val NAME_TAKEN = "name_taken"
        /** There are as many topics as there can be (v0.22) */
        const val TOO_MANY = "too_many"
        /** A configuration with a token or a password in it (v0.23); the message says where */
        const val HAS_SECRET = "has_secret"
        /** The coordinator can't write to its data folder (v0.23) */
        const val CANT_SAVE = "cant_save"
        /** How many videos and channels [place] and [getTopicsOf] take together (v0.22) */
        const val PLACE_AT_ONCE = 500

        /** What the coordinator pushes when no types are given (contract v0.3) */
        val DEFAULT_PUSH_TYPES =
            listOf(
                CoordinatorEventType.VIDEO_DOWNLOADED,
                CoordinatorEventType.VIDEO_FAILED,
                CoordinatorEventType.TA_BLOCKED,
                CoordinatorEventType.JELLYFIN_ITEM_ADDED,
            )

        private const val LINKS_PER_REQUEST = 100
        private const val PROGRESS_PER_REQUEST = 100
        private const val WRITES_PER_REQUEST = 200
        private const val SEEN_AT_ONCE = 500
        private const val CONTINUE_AT_ONCE = 500
        private const val SEGMENTS_OF_AT_ONCE = 100
        private const val PLAYER_MAX = 64
        private const val ERROR_MAX = 300
        private const val CONFLICT = 409
        private const val PROGRESS_MESSAGE = "progress"

        // The comparison's writes say null outright, for a place or mark not written
        private val writesJson = Json {
            encodeDefaults = true
            explicitNulls = true
        }
        private val JSON_TYPE = "application/json".toMediaType()

        private const val NOT_SET_UP = "The media coordinator is not set up"
        private const val FEATURES_KEPT_MS = 15 * 60_000L
        private const val RECONNECT_MS = 1_000L
        private const val POLL_MS = 30_000L
        // Ten half-minutes of asking before the stream is tried again
        private const val POLL_ROUNDS = 10
    }
}
