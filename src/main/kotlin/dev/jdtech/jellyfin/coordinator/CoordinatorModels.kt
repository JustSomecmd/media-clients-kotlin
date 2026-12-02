package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

// The media coordinator's API objects, as in its contract (claude/coordinator-contract.md in the
// Multimedia Server project, docs/contract.md in JustSomecmd/media-coordinator).

/** What the coordinator is and has. [device] is the token's device when one was sent. */
@Serializable
data class CoordinatorPing(
    val name: String? = null,
    val version: String? = null,
    /** The contract version it follows, such as "0.1". */
    val contract: String? = null,
    /** Its optional parts, as [CoordinatorFeature] names. */
    val features: List<String> = emptyList(),
    val device: CoordinatorDevice? = null,
)

/** A device token's owner, as the Devices page names it. */
@Serializable
data class CoordinatorDevice(
    val name: String,
    /** `app`, or `feeds` for the feed reader */
    val kind: String = "app",
    val created: String? = null,
)

/** The names of the coordinator's optional parts in its ping. */
object CoordinatorFeature {
    /** Device tokens and the ping's `device` (v0.1) */
    const val DEVICES = "devices"
    /** `GET /api/events` (v0.1) */
    const val EVENTS = "events"
    /** `GET /api/stream` (v0.1) */
    const val STREAM = "stream"
    /** The `video_*` events (v0.1) */
    const val VIDEO_EVENTS = "video_events"
}

/** The event types the library knows. Apps ignore the rest, as the contract asks. */
object CoordinatorEventType {
    /** The feed reader found a new upload, and the coordinator is handing it to TubeArchivist */
    const val VIDEO_FOUND = "video_found"
    /** TubeArchivist has the video in its library, so it plays */
    const val VIDEO_DOWNLOADED = "video_downloaded"
    /** TubeArchivist didn't take it and the coordinator has given up; `message` says why */
    const val VIDEO_FAILED = "video_failed"
}

/** Something that happened on the coordinator. [data] depends on [type]. */
@Serializable
data class CoordinatorEvent(
    /** A number that only goes up; an app keeps the last one it handled. */
    val id: Long,
    val type: String,
    val at: String? = null,
    val data: JsonObject = JsonObject(emptyMap()),
) {
    /** [data] of a `video_*` event; null for other types. */
    val video: CoordinatorVideoEvent?
        get() =
            if (!type.startsWith("video_")) null
            else
                try {
                    eventDataJson.decodeFromJsonElement<CoordinatorVideoEvent>(data)
                } catch (_: Exception) {
                    null
                }
}

// For reading an event's data, which may carry fields this version doesn't know
private val eventDataJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/** What a `video_found`, `video_downloaded` or `video_failed` event says about the video. */
@Serializable
data class CoordinatorVideoEvent(
    @SerialName("youtube_id") val youtubeId: String,
    val title: String? = null,
    @SerialName("channel_id") val channelId: String? = null,
    val channel: String? = null,
    /** `videos`, `shorts` or `streams` */
    val kind: String? = null,
    val published: String? = null,
    @SerialName("found_at") val foundAt: String? = null,
    /** Why it failed, on `video_failed` */
    val message: String? = null,
)

/**
 * A page of events, oldest first. [lastId] is the newest the coordinator has; [gap] means some
 * after the ID asked for were already removed (they're kept 7 days), so what an app shows should be
 * loaded again.
 */
@Serializable
data class CoordinatorEvents(
    val events: List<CoordinatorEvent> = emptyList(),
    @SerialName("last_id") val lastId: Long? = null,
    val gap: Boolean = false,
)

/** What following the coordinator brings, in order. */
sealed interface CoordinatorUpdate {
    /**
     * Connected (again). [lastId] is the newest event at that moment; [gap] means events were
     * missed while away, so what an app shows should be loaded again.
     */
    data class Ready(val lastId: Long?, val gap: Boolean) : CoordinatorUpdate

    /** An event, in order, once. */
    data class Event(val event: CoordinatorEvent) : CoordinatorUpdate

    /**
     * The stream can't be held, such as with 16 streams already open; events now come by asking
     * every half minute until it can.
     */
    data object Polling : CoordinatorUpdate
}

@Serializable
internal data class CoordinatorReady(
    @SerialName("last_id") val lastId: Long? = null,
    val gap: Boolean = false,
)
