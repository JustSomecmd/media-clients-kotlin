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
    /**
     * Whether the coordinator writes progress itself (v0.4), as a [CoordinatorProgressWrites] name;
     * given with [CoordinatorFeature.PROGRESS]. Apps go on writing themselves unless it's `on`.
     */
    @SerialName("progress_writes") val progressWrites: String? = null,
    /**
     * When a TubeArchivist video counts as watched (v0.15), given with
     * [CoordinatorFeature.WATCHED_RULE]; null from older coordinators.
     */
    @SerialName("watched_rule") val watchedRule: CoordinatorWatchedRule? = null,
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
    /**
     * `ta_blocked` events (v0.2), while the coordinator has a TubeArchivist token. An app that
     * checks TubeArchivist's tasks for bot detection itself stops while this is listed.
     */
    const val TA_BLOCKED = "ta_blocked"
    /**
     * `channel_subscribed` and `channel_unsubscribed` (v0.2), while it has a TubeArchivist token
     */
    const val SUBSCRIPTION_EVENTS = "subscription_events"
    /** `jellyfin_item_added` (v0.2), while it's signed in to Jellyfin */
    const val JELLYFIN_EVENTS = "jellyfin_events"
    /** `/api/links` (v0.3): what a video or episode is on the other servers */
    const val LINKS = "links"
    /** `/api/push` (v0.3): events pushed to the device's UnifiedPush endpoint */
    const val UNIFIED_PUSH = "unified_push"
    /**
     * `/api/progress`, `/api/continue`, the stream's `progress` messages (v0.4) and the
     * `progress_writes_changed` event (v0.5)
     */
    const val PROGRESS = "progress"
    /**
     * `POST /api/continue/remove` and `/restore`, and the `continue_changed` event (v0.25): videos
     * taken off Continue watching with their places kept
     */
    const val CONTINUE_REMOVE = "continue_remove"
    /** `POST /api/progress/writes` (v0.6): apps report the progress writes they make themselves */
    const val PROGRESS_COMPARE = "progress_compare"
    /** `GET /api/removed` and the `video_removed` event (v0.7) */
    const val REMOVED_LIST = "removed_list"
    /**
     * The list of [REMOVED_LIST] and its event have only what YouTube itself says can't be watched
     * there any more, each with the reason (v0.24)
     */
    const val REMOVED_CHECKED = "removed_checked"
    /** `kind` and `counts` on `GET /api/removed` (v0.28): members only apart from the rest */
    const val REMOVED_KINDS = "removed_kinds"
    /** `GET /api/watch-later`, `POST /api/watch-later/changed` and `watch_later_changed` (v0.7) */
    const val WATCH_LATER = "watch_later"
    /** `GET /api/channels/featured` (v0.7) */
    const val FEATURED_CHANNELS = "featured_channels"
    /** `GET /api/channels/sizes` (v0.10) */
    const val CHANNEL_SIZES = "channel_sizes"
    /** `GET /api/channels/<channel ID>/videos` (v0.17): every video ID of a channel */
    const val CHANNEL_VIDEOS = "channel_videos"
    /** `GET /api/history` (v0.11) */
    const val HISTORY = "history"
    /** `POST` and `GET /api/seen`, `GET /api/seen/channels` and the `seen_changed` event (v0.12) */
    const val SEEN_VIDEOS = "seen_videos"
    /** `POST /api/seen/unseen` (v0.13): videos count as unseen again */
    const val SEEN_UNMARK = "seen_unmark"
    /** `video=1` on `GET /api/continue` and `GET /api/history` (v0.14) */
    const val VIDEO_OBJECTS = "video_objects"
    /** `GET` and `PATCH /api/settings` and the `settings_changed` event (v0.8) */
    const val SETTINGS = "settings"
    /** `/api/playlist-sessions` and the `playlist_session_changed` event (v0.8) */
    const val PLAYLIST_SESSIONS = "playlist_sessions"
    /** `video=1` on `GET /api/playlist-sessions` (v0.18): each session's video to carry on with */
    const val PLAYLIST_SESSION_VIDEOS = "playlist_session_videos"
    /**
     * `GET /api/playlists`, `GET /api/playlists/<id>`, `POST /api/playlists/<id>/changed` and the
     * `playlist_changed` event (v0.19): what's in TubeArchivist's playlists
     */
    const val PLAYLISTS = "playlists"
    /** Making, changing and deleting TubeArchivist's own playlists (v0.19) */
    const val PLAYLIST_EDITS = "playlist_edits"
    /** `/api/topics`: videos of channels that aren't followed, sorted (v0.22) */
    const val TOPICS = "topics"
    /** `suggested` on the videos in Unsorted (v0.22) */
    const val TOPIC_SUGGESTIONS = "topic_suggestions"
    /** `POST /api/channels/changed` (v0.22) */
    const val CHANNELS_CHANGED = "channels_changed"
    /** `GET /api/search` (v0.23): channels, playlists and videos, forgiving typos */
    const val SEARCH = "search"
    /** `/api/client-configs` (v0.23): each app's configuration, kept as files */
    const val CLIENT_CONFIGS = "client_configs"
    /** `/api/segments` and the `segments_changed` event: parts of videos marked by hand to skip */
    const val SEGMENTS = "segments"
    /** `GET /api/servers` (v0.8): where the apps reach each server, never a token */
    const val SERVER_ADDRESSES = "server_addresses"
    /** `PUT`/`GET /api/holdings`, `/api/holdings/others` and the `held_*` events (v0.9) */
    const val HOLDINGS = "holdings"
    /**
     * `GET` and `PUT /api/watched-rule`, `watched_rule` in the ping and the `watched_rule_changed`
     * event (v0.15): the coordinator's own rule for when TubeArchivist videos count as watched
     */
    const val WATCHED_RULE = "watched_rule"
    /**
     * `GET /api/vpn`, `POST /api/vpn/switch` and the `vpn_server_changed` event (v0.16): a new VPN
     * server for TubeArchivist, listed while gluetun is set up on the coordinator
     */
    const val VPN_SWITCH = "vpn_switch"
}

/** The values of the ping's `progress_writes` (v0.4). */
object CoordinatorProgressWrites {
    /** Saves are kept; nothing is written or listed */
    const val OFF = "off"
    /** Nothing is written; each write it would make is listed (the default) */
    const val LOG = "log"
    /** The coordinator writes progress, so apps stop writing it themselves */
    const val ON = "on"
}

/** The event types the library knows. Apps ignore the rest, as the contract asks. */
object CoordinatorEventType {
    /** The feed reader found a new upload, and the coordinator is handing it to TubeArchivist */
    const val VIDEO_FOUND = "video_found"
    /** TubeArchivist has the video in its library, so it plays */
    const val VIDEO_DOWNLOADED = "video_downloaded"
    /** TubeArchivist didn't take it and the coordinator has given up; `message` says why */
    const val VIDEO_FAILED = "video_failed"
    /** YouTube's bot detection stopped a TubeArchivist task (v0.2) */
    const val TA_BLOCKED = "ta_blocked"
    /** A channel was subscribed in TubeArchivist (v0.2) */
    const val CHANNEL_SUBSCRIBED = "channel_subscribed"
    /** A channel was unsubscribed in TubeArchivist (v0.2) */
    const val CHANNEL_UNSUBSCRIBED = "channel_unsubscribed"
    /** A movie, episode, video or music video was added to Jellyfin (v0.2) */
    const val JELLYFIN_ITEM_ADDED = "jellyfin_item_added"
    /** Only pushed, by `POST /api/push/test`, with a null id (v0.3) */
    const val PUSH_TEST = "push_test"
    /** `progress_writes` changed on the coordinator's Settings page (v0.5) */
    const val PROGRESS_WRITES_CHANGED = "progress_writes_changed"
    /** Videos were taken off Continue watching, or put back (v0.25) */
    const val CONTINUE_CHANGED = "continue_changed"
    /**
     * A video can't be watched on YouTube any more (v0.7). Its name starts with `video_` but it
     * isn't a download: read it with [CoordinatorEvent.removed].
     */
    const val VIDEO_REMOVED = "video_removed"
    /** Watch Later's playlist or one of its counts changed (v0.7) */
    const val WATCH_LATER_CHANGED = "watch_later_changed"
    /** A device changed shared settings (v0.8) */
    const val SETTINGS_CHANGED = "settings_changed"
    /** A note of a playlist being watched changed what the coordinator holds (v0.8) */
    const val PLAYLIST_SESSION_CHANGED = "playlist_session_changed"
    /** A playlist was made, changed, renamed or deleted (v0.19) */
    const val PLAYLIST_CHANGED = "playlist_changed"
    /** Topics, what's in them or what's on the Channels tab changed (v0.22) */
    const val TOPICS_CHANGED = "topics_changed"
    /** A segment of a video was marked, changed or taken away by hand */
    const val SEGMENTS_CHANGED = "segments_changed"
    /** An archived video this device holds was handed over to TubeArchivist's copy (v0.9) */
    const val HELD_VIDEO_HANDED_OVER = "held_video_handed_over"
    /** Transcripts of episodes this device holds changed (v0.9) */
    const val HELD_TRANSCRIPT_CHANGED = "held_transcript_changed"
    /** Videos were seen, or a read of TubeArchivist changed channels' unseen counts (v0.12) */
    const val SEEN_CHANGED = "seen_changed"
    /** The rule for when TubeArchivist videos count as watched was changed (v0.15) */
    const val WATCHED_RULE_CHANGED = "watched_rule_changed"
    /** TubeArchivist's VPN moved to a new server (v0.16) */
    const val VPN_SERVER_CHANGED = "vpn_server_changed"
}

/** Something that happened on the coordinator. [data] depends on [type]. */
@Serializable
data class CoordinatorEvent(
    /** A number that only goes up; an app keeps the last one it handled. */
    val id: Long,
    val type: String,
    val at: String? = null,
    val data: JsonObject = JsonObject(emptyMap()),
    /**
     * Set on a pushed event too long for one push message (v0.3): its text was cut, or only [id],
     * [type] and [at] are left. The whole event is in `GET /api/events`.
     */
    val cut: Boolean = false,
) {
    /** [data] of a `video_found`, `video_downloaded` or `video_failed` event; null for others. */
    val video: CoordinatorVideoEvent?
        get() =
            if (type.startsWith("video_") && type != CoordinatorEventType.VIDEO_REMOVED) readData()
            else null

    /** [data] of a `video_removed` event (v0.7); null for other types. */
    val removed: CoordinatorRemovedVideo?
        get() = if (type == CoordinatorEventType.VIDEO_REMOVED) readData() else null

    /** [data] of a `watch_later_changed` event (v0.7); null for other types. */
    val watchLater: CoordinatorWatchLater?
        get() = if (type == CoordinatorEventType.WATCH_LATER_CHANGED) readData() else null

    /** [data] of a `settings_changed` event (v0.8); null for other types. */
    val settingsChange: CoordinatorSettingsChange?
        get() = if (type == CoordinatorEventType.SETTINGS_CHANGED) readData() else null

    /** [data] of a `held_video_handed_over` event (v0.9); null for other types. */
    val heldHandOver: CoordinatorHeldHandOver?
        get() = if (type == CoordinatorEventType.HELD_VIDEO_HANDED_OVER) readData() else null

    /** [data] of a `held_transcript_changed` event (v0.9); null for other types. */
    val heldTranscripts: CoordinatorHeldTranscripts?
        get() = if (type == CoordinatorEventType.HELD_TRANSCRIPT_CHANGED) readData() else null

    /** [data] of a `seen_changed` event (v0.12); null for other types. */
    val seenChange: CoordinatorSeenChange?
        get() = if (type == CoordinatorEventType.SEEN_CHANGED) readData() else null

    /** [data] of a `playlist_session_changed` event (v0.8); null for other types. */
    val playlistSessionChange: CoordinatorPlaylistSessionChange?
        get() = if (type == CoordinatorEventType.PLAYLIST_SESSION_CHANGED) readData() else null

    /** [data] of a `playlist_changed` event (v0.19); null for other types. */
    val playlistChange: CoordinatorPlaylistEvent?
        get() = if (type == CoordinatorEventType.PLAYLIST_CHANGED) readData() else null

    /** [data] of a `topics_changed` event (v0.22); null for other types. */
    val topicsChange: CoordinatorTopicsEvent?
        get() = if (type == CoordinatorEventType.TOPICS_CHANGED) readData() else null

    /** [data] of a `segments_changed` event; null for other types. */
    val segmentsChange: CoordinatorSegmentsChange?
        get() = if (type == CoordinatorEventType.SEGMENTS_CHANGED) readData() else null

    /** [data] of a `ta_blocked` event; null for other types. */
    val taBlocked: CoordinatorTaBlocked?
        get() = if (type == CoordinatorEventType.TA_BLOCKED) readData() else null

    /** [data] of a `channel_subscribed` or `channel_unsubscribed` event; null for other types. */
    val channel: CoordinatorChannelEvent?
        get() =
            if (
                type == CoordinatorEventType.CHANNEL_SUBSCRIBED ||
                    type == CoordinatorEventType.CHANNEL_UNSUBSCRIBED
            )
                readData()
            else null

    /** [data] of a `jellyfin_item_added` event; null for other types. */
    val jellyfinItem: CoordinatorJellyfinItem?
        get() = if (type == CoordinatorEventType.JELLYFIN_ITEM_ADDED) readData() else null

    /** [data] of a `progress_writes_changed` event (v0.5); null for other types. */
    val progressWritesChange: CoordinatorProgressWritesChange?
        get() = if (type == CoordinatorEventType.PROGRESS_WRITES_CHANGED) readData() else null

    /** [data] of a `continue_changed` event (v0.25); null for other types. */
    val continueChange: CoordinatorContinueChange?
        get() = if (type == CoordinatorEventType.CONTINUE_CHANGED) readData() else null

    /** [data] of a `vpn_server_changed` event (v0.16); null for other types. */
    val vpnChange: CoordinatorVpnSwitch?
        get() = if (type == CoordinatorEventType.VPN_SERVER_CHANGED) readData() else null

    /** [data] of a `watched_rule_changed` event (v0.15); null for other types. */
    val watchedRuleChange: CoordinatorWatchedRule?
        get() = if (type == CoordinatorEventType.WATCHED_RULE_CHANGED) readData() else null

    private inline fun <reified T> readData(): T? =
        try {
            eventDataJson.decodeFromJsonElement<T>(data)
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

/** What a `ta_blocked` event says: which TubeArchivist task YouTube's bot detection stopped. */
@Serializable
data class CoordinatorTaBlocked(
    @SerialName("task_id") val taskId: String,
    /** TubeArchivist's task name, such as `download_pending` */
    val name: String? = null,
    /** The task in words, such as "The download queue" */
    val label: String? = null,
    @SerialName("date_done") val dateDone: String? = null,
    /** The start of TubeArchivist's error, up to 300 characters */
    val message: String? = null,
)

/** What a `channel_subscribed` or `channel_unsubscribed` event says. */
@Serializable
data class CoordinatorChannelEvent(
    @SerialName("channel_id") val channelId: String,
    /** The channel's name */
    val channel: String? = null,
)

/** What a `jellyfin_item_added` event says about the new item. */
@Serializable
data class CoordinatorJellyfinItem(
    @SerialName("jellyfin_id") val jellyfinId: String,
    val name: String? = null,
    /** Jellyfin's item type: `Movie`, `Episode`, `Video` or `MusicVideo` */
    val type: String? = null,
    val created: String? = null,
    val path: String? = null,
    @SerialName("provider_ids") val providerIds: Map<String, String> = emptyMap(),
    /** For an episode: its series' name, season and episode numbers */
    val series: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val year: Int? = null,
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
     * A progress save that changed what the coordinator keeps (v0.4), from any device or player.
     * Not an event: it has no ID and isn't sent again after a reconnection.
     */
    data class Progress(val progress: CoordinatorProgress) : CoordinatorUpdate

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
