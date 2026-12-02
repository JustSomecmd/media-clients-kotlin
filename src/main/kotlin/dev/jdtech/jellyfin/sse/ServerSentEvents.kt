package dev.jdtech.jellyfin.sse

import java.io.IOException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.callbackFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.sse.EventSource
import okhttp3.sse.EventSourceListener
import okhttp3.sse.EventSources

/** One message of a server-sent events stream: its `event:` name and its `data:`. */
internal class SseMessage(val type: String, val data: String, val id: String?)

/**
 * One connection to a server-sent events stream, as the coordinator's and the archiver's `GET
 * /api/stream` are: its messages in order, ending when the server closes it. A failed connection
 * ends the flow with [failure]'s exception for an error status, or with the [IOException] that
 * broke it.
 */
internal fun sseMessages(
    client: OkHttpClient,
    request: Request,
    failure: (code: Int, body: String) -> IOException,
): Flow<SseMessage> = callbackFlow {
    val listener =
        object : EventSourceListener() {
            override fun onEvent(
                eventSource: EventSource,
                id: String?,
                type: String?,
                data: String,
            ) {
                trySend(SseMessage(type ?: "message", data, id))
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
    val source = EventSources.createFactory(client).newEventSource(request, listener)
    awaitClose { source.cancel() }
}
    .buffer(Channel.UNLIMITED)

/** How long to wait before trying a stream again after [failures] failures in a row. */
internal fun sseRetryDelay(failures: Int): Long =
    (2_000L shl (failures - 1).coerceIn(0, 5)).coerceAtMost(60_000L)
