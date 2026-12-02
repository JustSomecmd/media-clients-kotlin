package dev.jdtech.jellyfin.coordinator

import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources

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
}

/**
 * Talks to the media coordinator (JustSomecmd/media-coordinator), which keeps what Tubedroid and
 * Winchivist share apart from JRWI: TubeArchivist's downloads and, in later phases, links between
 * the servers, progress and lists. Contract v0.1: the ping, events and the live stream.
 */
class CoordinatorApi(private val config: CoordinatorConfig) {
    private val client =
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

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
        featureCache = Triple(base, ping.features.toSet(), System.currentTimeMillis())
        return ping
    }

    /** What the coordinator is and has, and whose the token is. */
    suspend fun getPing(): CoordinatorPing {
        val ping = json.decodeFromString(CoordinatorPing.serializer(), get(url("api/ping")))
        baseUrl?.let {
            featureCache = Triple(it, ping.features.toSet(), System.currentTimeMillis())
        }
        return ping
    }

    // Its address, its features and when they were read
    @Volatile private var featureCache: Triple<String, Set<String>, Long>? = null

    /**
     * The coordinator's optional parts, as [CoordinatorFeature] names: read once, and again after a
     * while or for another address. Empty when it isn't set up or can't be reached, so an app then
     * does as it would without a coordinator.
     */
    suspend fun features(): Set<String> {
        val base = baseUrl ?: return emptySet()
        val now = System.currentTimeMillis()
        featureCache?.let { (url, features, at) ->
            if (url == base && now - at < FEATURES_KEPT_MS) return features
        }
        return try {
            getPing().features.toSet()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptySet()
        }
    }

    suspend fun has(feature: String): Boolean = feature in features()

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
            delay(if (failed) retryDelay(failures) else RECONNECT_MS)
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
                    emit(CoordinatorUpdate.Event(event))
                }
            }
            if (last == null) last = page.lastId
        }
        return last
    }

    private class SseMessage(val type: String, val data: String)

    // One connection to the stream, ending when the coordinator closes it
    private fun streamOnce(lastEventId: Long?): Flow<SseMessage> = callbackFlow {
        val request =
            request(url("api/stream"), token ?: throw IOException(NOT_SET_UP))
                .newBuilder()
                .header("Accept", "text/event-stream")
                .apply { lastEventId?.let { header("Last-Event-ID", it.toString()) } }
                .build()
        val listener =
            object : EventSourceListener() {
                override fun onEvent(
                    eventSource: EventSource,
                    id: String?,
                    type: String?,
                    data: String,
                ) {
                    trySend(SseMessage(type ?: "message", data))
                }

                override fun onClosed(eventSource: EventSource) {
                    close()
                }

                override fun onFailure(
                    eventSource: EventSource,
                    t: Throwable?,
                    response: Response?,
                ) {
                    val error =
                        if (response != null && !response.isSuccessful) {
                            val body =
                                try {
                                    response.body.string()
                                } catch (_: Exception) {
                                    ""
                                }
                            failure(response.code, body)
                        } else {
                            t as? IOException ?: IOException(t?.message ?: "The stream failed", t)
                        }
                    close(error)
                }
            }
        val source = EventSources.createFactory(streamClient).newEventSource(request, listener)
        awaitClose { source.cancel() }
    }
        .buffer(Channel.UNLIMITED)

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

    private suspend fun execute(request: Request): String =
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

        private const val NOT_SET_UP = "The media coordinator is not set up"
        private const val FEATURES_KEPT_MS = 15 * 60_000L
        private const val RECONNECT_MS = 1_000L
        private const val POLL_MS = 30_000L
        // Ten half-minutes of asking before the stream is tried again
        private const val POLL_ROUNDS = 10

        /** How long to wait before trying again after [failures] failures in a row. */
        internal fun retryDelay(failures: Int): Long =
            (2_000L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(60_000L)
    }
}
