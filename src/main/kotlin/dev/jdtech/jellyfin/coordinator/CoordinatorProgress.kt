package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Contract v0.4 to v0.6: progress and watched, and comparing the apps' own writes.

/**
 * A place the coordinator keeps: a TubeArchivist video by [youtubeId], or a Jellyfin item by
 * [jellyfinId]. A Jellyfin item that is TubeArchivist's copy of a video counts as the video, and
 * has its [youtubeId] too. [position] is null for something never saved.
 */
@Serializable
data class CoordinatorProgress(
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("jellyfin_id") val jellyfinId: String? = null,
    val position: Double? = null,
    val duration: Double? = null,
    val finished: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
    /** The device whose token saved it, or `Jellyfin` for a play in Jellyfin's own clients */
    val device: String? = null,
    /** The player that saved it, as the app named it */
    val player: String? = null,
    /** `app`, or `jellyfin` for a place read from Jellyfin's own clients */
    val source: String? = null,
    /**
     * TubeArchivist's own video, with the coordinator's place and mark laid over its `player`, on
     * Continue watching asked with `video = true` (v0.14); null otherwise, or when TubeArchivist
     * couldn't be asked.
     */
    val video: TaVideo? = null,
)

/** The answer of `GET /api/progress?since=`: ask again from [nextSince] while [more]. */
@Serializable
data class CoordinatorProgressPage(
    val items: List<CoordinatorProgress> = emptyList(),
    val more: Boolean = false,
    @SerialName("next_since") val nextSince: String? = null,
)

/**
 * When a TubeArchivist video counts as watched (v0.15): with at most [leftSeconds] left, or the
 * last [shortPercent] of a video where that's shorter; within a second of the end when either is 0.
 * Read from the answers of `GET` and `PUT /api/watched-rule`, from the ping (the two numbers alone)
 * and from the event `watched_rule_changed` (with [device]).
 */
@Serializable
data class CoordinatorWatchedRule(
    @SerialName("left_seconds") val leftSeconds: Double = DEFAULT_LEFT_SECONDS,
    @SerialName("short_percent") val shortPercent: Double = DEFAULT_SHORT_PERCENT,
    /** `saved`, or `default` before the coordinator has a rule of its own */
    val source: String? = null,
    /** When it was last changed */
    val updated: String? = null,
    /** Who last changed it: a device's name, or `the archive` for the first copy */
    val device: String? = null,
) {
    /** Whether [positionMs] of a [durationMs] long video counts as watched by this rule. */
    fun isWatched(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0) return false
        val lengthSeconds = durationMs / 1000.0
        val window =
            if (leftSeconds <= 0 || shortPercent <= 0) 1.0
            else minOf(leftSeconds, shortPercent / 100 * lengthSeconds)
        return (durationMs - positionMs) / 1000.0 <= window
    }

    companion object {
        /** The coordinator's rule before it has one of its own, as the archive's default */
        const val DEFAULT_LEFT_SECONDS = 120.0
        const val DEFAULT_SHORT_PERCENT = 5.0
        /** What `PUT /api/watched-rule` takes */
        const val MAX_LEFT_SECONDS = 3600.0
        const val MAX_SHORT_PERCENT = 50.0
    }
}

/** The data of a `progress_writes_changed` event (v0.5). */
@Serializable
data class CoordinatorProgressWritesChange(val from: String? = null, val to: String? = null)

/** Where an app wrote progress itself, for [CoordinatorProgressWrite.target]. */
object CoordinatorWriteTarget {
    const val TUBEARCHIVIST = "tubearchivist"
    const val JELLYFIN = "jellyfin"
    /** Only for a place copied to the archiver from elsewhere, not the app's own JRWI saves */
    const val ARCHIVER = "archiver"
}

/**
 * One progress write an app made itself (v0.6), reported for the coordinator's comparison while it
 * lists [CoordinatorFeature.PROGRESS_COMPARE].
 */
@Serializable
data class CoordinatorProgressWrite(
    /** A [CoordinatorWriteTarget] name */
    val target: String,
    /** The YouTube ID, the Jellyfin item ID, or the archiver's post ID written to */
    val id: String,
    /** When it was made, with a UTC offset */
    val at: String,
    /** The place written, in seconds; null for a write that only set the watched mark */
    val position: Double? = null,
    /** The mark the write set, or null when it left it to the server */
    val watched: Boolean? = null,
    val player: String? = null,
    /** What was playing, when it isn't [id] */
    val played: String? = null,
    /** Whether the server took it */
    val ok: Boolean = true,
    /** The server's answer when it didn't, up to 300 characters */
    val error: String? = null,
)

@Serializable
internal data class CoordinatorProgressSave(
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("jellyfin_id") val jellyfinId: String? = null,
    val position: Double,
    val duration: Double? = null,
    val player: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    val finished: Boolean? = null,
)

@Serializable
internal data class CoordinatorProgressList(val progress: List<CoordinatorProgress> = emptyList())

@Serializable
internal data class CoordinatorContinue(val items: List<CoordinatorProgress> = emptyList())

/** How many of the videos sent weren't off, or on, Continue watching yet. */
@Serializable internal data class CoordinatorContinueMoved(val changed: Int = 0)

/**
 * [data][CoordinatorEvent.data] of a `continue_changed` event: the videos [device] took off
 * Continue watching, or put back when they're not [removed]. One that's played again comes back
 * without it, on the stream's `progress` message.
 */
@Serializable
data class CoordinatorContinueChange(
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    val removed: Boolean = true,
    val device: String? = null,
)

@Serializable internal data class CoordinatorWrites(val writes: List<CoordinatorProgressWrite>)

@Serializable internal data class CoordinatorWritesKept(val kept: Int = 0)

// Contract v0.11: what was watched each day.

/**
 * What was watched on [date] (the coordinator's own day, `YYYY-MM-DD`), in the order each thing was
 * first played that day, and the [days] kept (30), newest first.
 */
@Serializable
data class CoordinatorHistory(
    val date: String,
    val items: List<CoordinatorHistoryItem> = emptyList(),
    val days: List<String> = emptyList(),
)

/**
 * One thing played on a day, however often: a TubeArchivist video ([kind] `youtube`, by
 * [youtubeId]), Jellyfin's own movie or episode (`jellyfin`, by [jellyfinId]) or the archiver's
 * item (`jrwi`, by [jrwiItem]; a JRWI episode's YouTube upload counts as its episode). [device] is
 * the first play's.
 */
@Serializable
data class CoordinatorHistoryItem(
    val kind: String,
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("jellyfin_id") val jellyfinId: String? = null,
    @SerialName("jrwi_item") val jrwiItem: Long? = null,
    @SerialName("first_played") val firstPlayed: String,
    @SerialName("last_played") val lastPlayed: String? = null,
    val device: String? = null,
    /**
     * TubeArchivist's own video for a `youtube` entry, asked with `video = true` (v0.14); null
     * otherwise, or when TubeArchivist doesn't have it or couldn't be asked.
     */
    val video: TaVideo? = null,
)
