package dev.jdtech.jellyfin.jrwi

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

// The JRWI archiver's API objects, as described in the project doc "JRWI archiver + Tubedroid
// integration". Fields the archiver can leave out or set to null have defaults here.

@Serializable
data class JrwiPing(
    val name: String? = null,
    val version: String? = null,
    /** The version of the contract the archiver follows (v0.17). */
    val contract: String? = null,
    /** Its optional parts (v0.17), as [JrwiFeature] names; null before 0.9.7. */
    val features: List<String>? = null,
    /**
     * How many seconds before the end of a version an episode counts as watched (v0.22), from the
     * archiver's settings; null before 0.11.0.
     */
    @SerialName("watched_left") val watchedLeft: Double? = null,
)

/** The names of the archiver's optional parts in its ping (v0.17). */
object JrwiFeature {
    /** `GET /api/continue` */
    const val CONTINUE = "continue"
    /** `GET /api/feed` */
    const val FEED = "feed"
    /** `GET /api/tags`, and `tag` on posts and items */
    const val TAGS = "tags"
    /** `GET /api/stats` */
    const val STATS = "stats"
    /** `progress` on single posts */
    const val POST_PROGRESS = "post_progress"
    /** `POST /api/stop` */
    const val STOP = "stop"
    /** `POST /api/reparse`, asked of the archiver for the app's Downloads server side */
    const val REPARSE = "reparse"
    /** `GET /api/podcast` and `POST /api/podcast/read`, asked of the archiver likewise */
    const val PODCAST = "podcast"
    /** `GET /api/transcript/{postId}`: an episode's transcript, timed by the archiver (v0.23) */
    const val TRANSCRIPT = "transcript"
    /** The archiver decides when an episode is watched, for saves without `finished` (v0.22) */
    const val WATCHED = "watched"
    /** `parts` on a transcript's long lines (v0.42) */
    const val TRANSCRIPT_PARTS = "transcript_parts"
    /** `id` on events, and `after` on `GET /api/events` (v0.33) */
    const val EVENT_IDS = "event_ids"
    /** `device` and `player` on progress saves (v0.33) */
    const val SAVE_DEVICE = "save_device"
    /** A kept video's YouTube post takes positions in the YouTube video's timeline (v0.33) */
    const val YOUTUBE_PROGRESS = "youtube_progress"
    /** `GET /api/items/{postId}/next` (v0.33) */
    const val NEXT = "next"
    /** `shows` in `GET /api/stats` (v0.33) */
    const val SHOW_COUNTS = "show_counts"
    /** A second API token, for the media coordinator (v0.33) */
    const val COORDINATOR_TOKEN = "coordinator_token"
    /** `GET /api/stream`: events, progress saves and the status as they come (v0.34) */
    const val STREAM = "stream"
    /** `POST /api/tubearchivist/seen` (v0.34) */
    const val TA_SEEN = "ta_seen"
    /** `files_changed` events (v0.34) */
    const val FILES_CHANGED = "files_changed"
    /** `transcript_changed` events (v0.34) */
    const val TRANSCRIPT_EVENTS = "transcript_events"
    /** `job_waiting`, `job_claimed`, `job_released` and `job_timed` events (v0.34) */
    const val JOB_EVENTS = "job_events"
    /**
     * Just Rolled With It matched to its episodes (v0.36): `rolled` and `covers` on items, `GET
     * /api/items/{postId}/after`, `GET /api/rolled` and the `rolled_changed` event. Use 0.18.1 or
     * newer.
     */
    const val ROLLED = "rolled"
    /**
     * A show's picture for audio players (v0.37): `image` on items' `audio`, `audio_image` on shows
     */
    const val AUDIO_IMAGE = "audio_image"
    /** `GET /api/up-next` and hiding a show from it (v0.38) */
    const val UP_NEXT = "up_next"
    /** `GET /api/search` in transcripts and comments, and `around` on the comment lists (v0.44) */
    const val SEARCH_TEXT = "search_text"
}

/** The archiver's event types. Apps ignore the rest, as the contract asks. */
object JrwiEventType {
    /** An item has finished archiving */
    const val NEW_ITEM = "new_item"
    /** An item's archived video was deleted because TubeArchivist has it (v0.15) */
    const val VIDEO_HANDED_OVER = "video_handed_over"
    const val CHECK_FAILED = "check_failed"
    const val LOGIN_FAILED = "login_failed"
    /** Files the archiver changed in Jellyfin's folder (v0.34) */
    const val FILES_CHANGED = "files_changed"
    /** An episode's transcript lines changed, so a kept copy can be fetched again (v0.34) */
    const val TRANSCRIPT_CHANGED = "transcript_changed"
    /** An episode waits to be heard and nobody has claimed it (v0.34) */
    const val JOB_WAITING = "job_waiting"
    /** Someone claimed an episode to hear it, the server's own hearing included (v0.34) */
    const val JOB_CLAIMED = "job_claimed"
    /** A claim was let go of, or the server stopped hearing it without a timing (v0.34) */
    const val JOB_RELEASED = "job_released"
    /** An episode was heard (v0.34) */
    const val JOB_TIMED = "job_timed"
    /** A Just Rolled With It's episodes changed (v0.36), read with [JrwiEvent.rolledChange] */
    const val ROLLED_CHANGED = "rolled_changed"
}

/**
 * An episode's transcript as lines (v0.23), timed in the timeline of the post [postId] once the
 * archiver has heard the episode. Until then, or when it turned out to be another episode's,
 * [aligned] is false and every line is untimed.
 */
@Serializable
data class JrwiTranscript(
    @SerialName("post_id") val postId: Long? = null,
    val aligned: Boolean = false,
    /** The PDF it was read from. */
    val document: String? = null,
    val lines: List<JrwiTranscriptLine> = emptyList(),
)

/**
 * A speaker's turn as the transcript writes it, notes in brackets included. [speaker] is null for a
 * line that's a note of its own ("[laughter]") or a group's. [start] and [end] are seconds, null
 * for a line that couldn't be placed.
 */
@Serializable
data class JrwiTranscriptLine(
    val start: Double? = null,
    val end: Double? = null,
    val speaker: String? = null,
    val text: String = "",
    /**
     * Where a long turn's sentences begin and when they're said (v0.42), in order, the first at the
     * line's own start. Empty for a short line, an untimed one, and from an older archiver. Read
     * them with [JrwiTranscriptTimes.parts], which leaves out any that don't fit the text.
     */
    val parts: List<JrwiTranscriptPart> = emptyList(),
)

/**
 * A part of a long turn, about a sentence: its text begins at [from] in the line's, counted as
 * Kotlin does, and runs to the next part's, or to the end.
 */
@Serializable
data class JrwiTranscriptPart(
    val start: Double = 0.0,
    val end: Double = 0.0,
    val from: Int = 0,
)

/**
 * Finds the line being said at a moment, and the part of it: the last timed one whose start has
 * passed, as the web app has it.
 */
class JrwiTranscriptTimes(transcript: JrwiTranscript) {
    // The timed lines' places in the list, and their starts, in order
    private val timed: IntArray
    private val starts: DoubleArray

    init {
        val lines = if (transcript.aligned) transcript.lines else emptyList()
        val places = lines.indices.filter { lines[it].start != null }
        timed = places.toIntArray()
        starts = DoubleArray(places.size) { lines[places[it]].start!! }
    }

    /** Whether any line follows the sound. */
    val any: Boolean
        get() = timed.isNotEmpty()

    /**
     * The line being said at [seconds], as its place in the transcript's lines, or -1 before any.
     */
    fun lineAt(seconds: Double): Int {
        var low = 0
        var high = starts.size - 1
        var found = -1
        // A moment early, so a line lights up as it starts rather than just after
        val at = seconds + EARLY_SECONDS
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (starts[middle] <= at) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return if (found >= 0) timed[found] else -1
    }

    /**
     * The part of [line] being said at [seconds], as its place in [parts], or -1 when the line has
     * none. The first until the second starts, also before the line itself does.
     */
    fun partAt(line: JrwiTranscriptLine, seconds: Double): Int {
        val parts = parts(line)
        if (parts.isEmpty()) return -1
        return parts.indexOfLast { it.start <= seconds + EARLY_SECONDS }.coerceAtLeast(0)
    }

    companion object {
        private const val EARLY_SECONDS = 0.15

        /**
         * The parts of [line], or none when it has fewer than two or they don't cut its text: the
         * first has to begin at 0, and each later than the one before it, within the text.
         */
        fun parts(line: JrwiTranscriptLine): List<JrwiTranscriptPart> {
            val parts = line.parts
            val fits =
                parts.size >= 2 &&
                    line.start != null &&
                    parts.first().from == 0 &&
                    parts.last().from < line.text.length &&
                    parts.zipWithNext().all { (one, next) -> one.from < next.from }
            return if (fits) parts else emptyList()
        }
    }
}

/** A post in the feed (v0.17): the whole post, its first comments as the web feed picks them. */
data class JrwiFeedEntry(
    val post: JrwiItem,
    val topComments: List<JrwiComment> = emptyList(),
    /** It has more comments than [topComments]. */
    val moreComments: Boolean = false,
)

@Serializable
internal data class JrwiFeedExtras(
    @SerialName("top_comments") val topComments: List<JrwiComment> = emptyList(),
    @SerialName("more_comments") val moreComments: Boolean = false,
)

/** One page of a list. */
@Serializable
data class JrwiPage<T>(
    val items: List<T> = emptyList(),
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 50,
    val total: Int = 0,
) {
    val hasMore: Boolean
        get() = page * pageSize < total
}

/** A show from the site's Shows menu, or `other` for posts that belong to none. */
@Serializable
data class JrwiShow(
    val id: String,
    val name: String = "",
    val description: String = "",
    /** The show's own picture; null when it has none (both are the same picture since v0.12). */
    val poster: String? = null,
    val banner: String? = null,
    /** The picture to show for the show: its own, or the JRWI logo (v0.12). */
    val image: String? = null,
    /** The show's picture for audio players (v0.37), when it has one of its own for them. */
    @SerialName("audio_image") val audioImage: String? = null,
    @SerialName("item_count") val itemCount: Int = 0,
    val latest: String? = null,
    /** Only in a single show: its tabs with something in them, in the site's order. */
    val tabs: List<JrwiTab> = emptyList(),
    /** Only in a single show: the seasons of its episodes (v0.13). */
    val seasons: List<JrwiSeason> = emptyList(),
)

@Serializable
data class JrwiTab(
    val id: String,
    val name: String = "",
    val count: Int = 0,
    /** The seasons in the episodes and Just Rolled With It tabs (v0.14). */
    val seasons: List<JrwiSeason> = emptyList(),
)

/** A season of a show's tab, with its name when all its episodes share one. */
@Serializable data class JrwiSeason(val season: Int, val name: String? = null, val count: Int = 0)

/** A show and tab an item is listed in (v0.13). */
@Serializable data class JrwiPlace(val show: String, val tab: String)

/**
 * The video version of an item: an archived file that Jellyfin has, or a YouTube video that only
 * TubeArchivist can have.
 */
@Serializable
data class JrwiVideo(
    @SerialName("post_id") val postId: Long,
    @SerialName("jellyfin_path") val jellyfinPath: String? = null,
    val url: String? = null,
    val height: Int? = null,
    val size: Long? = null,
    val duration: Double? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("youtube_url") val youtubeUrl: String? = null,
    /**
     * Set when the item's archived video was deleted because TubeArchivist has the same video from
     * YouTube (v0.15). The video is then the YouTube one, and its [postId] the YouTube post.
     */
    @SerialName("handed_over") val handedOver: JrwiHandOver? = null,
) {
    /** On YouTube only, so played through TubeArchivist. */
    val isYoutube: Boolean
        get() = youtubeId != null && jellyfinPath == null
}

/**
 * A video handed over to TubeArchivist (v0.15). On an item's video, [postId] is the members-only
 * post the deleted file belonged to; on that post, it's the post with the YouTube version.
 */
@Serializable
data class JrwiHandOver(
    val at: String? = null,
    @SerialName("post_id") val postId: Long? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("youtube_url") val youtubeUrl: String? = null,
)

@Serializable
data class JrwiAudio(
    @SerialName("post_id") val postId: Long,
    val url: String,
    val mime: String? = null,
    val size: Long? = null,
    val duration: Double? = null,
    /**
     * The picture for audio players (v0.37, `audio_image`): the show's own picture for them when
     * the user set one, else the audio post's own picture. For the audio player, the lock screen
     * and the media notification in place of the item's thumbnail.
     */
    val image: String? = null,
)

/**
 * How the video and audio of an item line up: `audio position = video position + offset`. [checked]
 * is false when the archiver couldn't tell, and assumed no gap.
 */
@Serializable data class JrwiSync(val offset: Double = 0.0, val checked: Boolean = false)

/** A post, with its other versions folded in. The fields after [archived] are only in one item. */
@Serializable
data class JrwiItem(
    val id: Long,
    val title: String = "",
    val date: String? = null,
    val show: String = "other",
    val tab: String = "posts",
    /** Every tab the item is in within its own show (v0.12); [tab] is the main one. */
    val tabs: List<String> = emptyList(),
    /** Every show and tab the item is in, its own show first (v0.13). */
    val places: List<JrwiPlace> = emptyList(),
    /** episode, video, audio, youtube, art or post */
    val kind: String = "post",
    /**
     * The season of a numbered episode in its own show's episodes tab, or since v0.14 of its Just
     * Rolled With It; null means the first.
     */
    val season: Int? = null,
    val episode: Int? = null,
    val pinned: Boolean = false,
    val thumbnail: String? = null,
    val duration: Double? = null,
    val video: JrwiVideo? = null,
    val audio: JrwiAudio? = null,
    val sync: JrwiSync? = null,
    /** Where the episode was left, in its main post's timeline; null when it was never played. */
    val progress: JrwiProgress? = null,
    @SerialName("comment_count") val commentCount: Int? = null,
    @SerialName("like_count") val likeCount: Int? = null,
    val locked: Boolean = false,
    val archived: Boolean = false,
    @SerialName("body_html") val bodyHtml: String? = null,
    @SerialName("body_text") val bodyText: String? = null,
    @SerialName("original_url") val originalUrl: String? = null,
    val tags: List<String> = emptyList(),
    val access: String? = null,
    val images: List<JrwiImage> = emptyList(),
    val attachments: List<JrwiFile> = emptyList(),
    val links: List<JrwiLink> = emptyList(),
    val documents: List<JrwiFile> = emptyList(),
    val embeds: List<JrwiEmbed> = emptyList(),
    val versions: List<JrwiVersion> = emptyList(),
    val problems: List<String> = emptyList(),
    /** On a single post: which version it is, video, audio or youtube, or null (v0.7). */
    val version: String? = null,
    /** On a single post: its episode has other versions (v0.7). */
    val paired: Boolean = false,
    /** On a single post: the item it's grouped into, the same as [id] for a main post (v0.7). */
    @SerialName("item_id") val itemId: Long? = null,
    /** On a single post: when the archiver noticed the site no longer has it (v0.15). */
    @SerialName("removed_from_site") val removedFromSite: String? = null,
    /** On a single post whose video was handed over to TubeArchivist (v0.15). */
    @SerialName("handed_over") val handedOver: JrwiHandOver? = null,
    /** The episode has a transcript the archiver reads into lines (v0.23). */
    val transcript: Boolean = false,
    /** The Just Rolled With It items about this episode, oldest first (v0.36). */
    val rolled: List<Long> = emptyList(),
    /**
     * On a Just Rolled With It: the item IDs of the episodes it's about, in episode order (v0.36).
     */
    val covers: List<Long> = emptyList(),
    /**
     * In [JrwiAfter.rolled] only: this episode is the last the Rolled is about, so it's meant to be
     * watched now (v0.36).
     */
    @SerialName("after_this") val afterThis: Boolean = false,
) {
    /** Every tab the item is in within its own show, also from archivers older than v0.12. */
    val ownTabs: List<String>
        get() = tabs.ifEmpty { listOf(tab) }

    /** Seconds between the two versions, or none when the archiver doesn't say. */
    val offset: Double
        get() = sync?.offset ?: 0.0

    /** Both a video and an audio version, which share one position and watched state. */
    val hasBoth: Boolean
        get() = video != null && audio != null

    /** The moment in the audio that matches [videoSeconds] in the video. */
    fun audioSeconds(videoSeconds: Double): Double =
        (videoSeconds + offset).coerceIn(0.0, audio?.duration ?: Double.MAX_VALUE)

    /** The moment in the video that matches [audioSeconds] in the audio. */
    fun videoSeconds(audioSeconds: Double): Double =
        (audioSeconds - offset).coerceIn(0.0, video?.duration ?: Double.MAX_VALUE)

    /**
     * The post whose transcript lines to ask for, timed in the timeline of what plays: its audio,
     * or with [audio] false its video. Null when it has no transcript, or not that version.
     */
    fun transcriptPost(audio: Boolean): Long? =
        if (!transcript) null else if (audio) this.audio?.postId else video?.postId

    /** How far through the episode [progress] is, from 0 to 1; null unless partly played. */
    val playedFraction: Float?
        get() {
            val saved = progress?.takeIf { !it.finished && it.position > 0 } ?: return null
            // In the timeline of the version it was saved in
            val versionLength =
                if (saved.postId == audio?.postId) audio?.duration else video?.duration
            val length = saved.duration ?: versionLength ?: duration ?: return null
            if (length <= 0) return null
            return (saved.position / length).toFloat().coerceIn(0f, 1f)
        }
}

@Serializable data class JrwiImage(val url: String)

@Serializable data class JrwiFile(val name: String = "", val url: String, val size: Long? = null)

@Serializable data class JrwiLink(val text: String = "", val url: String)

@Serializable data class JrwiEmbed(val kind: String = "", val url: String)

@Serializable
data class JrwiVersion(
    @SerialName("post_id") val postId: Long,
    val title: String = "",
    val url: String? = null,
    val version: String? = null,
    /** When the archiver noticed the site no longer has this post (v0.15). */
    @SerialName("removed_from_site") val removedFromSite: String? = null,
)

@Serializable
data class JrwiComment(
    val id: String,
    /** The post it was made on, for an item's comments from more than one version. */
    @SerialName("post_id") val postId: Long? = null,
    val author: JrwiAuthor = JrwiAuthor(),
    val date: String? = null,
    @SerialName("date_text") val dateText: String? = null,
    @SerialName("body_html") val bodyHtml: String? = null,
    @SerialName("body_text") val bodyText: String = "",
    @SerialName("like_count") val likeCount: Int? = null,
    /** Pinned on the site, which lists it first. */
    val pinned: Boolean = false,
    /** The comment's own address on the site. */
    val link: String? = null,
    val replies: List<JrwiComment> = emptyList(),
)

/** Who wrote a comment: their name, picture and the badges next to the name. */
@Serializable
data class JrwiAuthor(
    /**
     * The member's ID on the site (v0.18), the same on all their comments even after a change of
     * name; null on the user's own comments and before 0.9.8.
     */
    val id: String? = null,
    val name: String = "",
    /** Null without a profile picture, where the site shows the name's first letter. */
    val avatar: String? = null,
    /** In the site's order: the membership tier, months as a member, and Verified. */
    val badges: List<JrwiBadge> = emptyList(),
    /**
     * The CSS colour the site shows the name in, which follows the tier, such as "rgb(1, 2, 3)".
     */
    val color: String? = null,
)

/**
 * A badge next to a commenter's name: the tier as a picture with its name, or months as a member as
 * an emoji and text. Any of the three can be missing.
 */
@Serializable
data class JrwiBadge(val name: String? = null, val icon: String? = null, val image: String? = null)

/**
 * How far an episode was played, in seconds in the timeline of the post [postId]: its video or its
 * audio. [finished] is shared by both.
 */
@Serializable
data class JrwiProgress(
    @SerialName("post_id") val postId: Long? = null,
    val position: Double = 0.0,
    val duration: Double? = null,
    val finished: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
    /** The device whose save holds this place (v0.33), such as "Pixel"; null when it didn't say. */
    val device: String? = null,
    /** Which player on that device saved it (v0.33), an ID it made when it opened. */
    val player: String? = null,
)

@Serializable
data class JrwiStatus(
    val running: Boolean = false,
    /**
     * What the check is doing, as a stable name (v0.16): starting, login, feed, pages, posts,
     * comments, tubearchivist, line_up, finishing, reparse or idle.
     */
    val step: String? = null,
    /** What the check is doing, and on which post or page, worded for people. */
    val phase: String? = null,
    val detail: String? = null,
    val progress: JrwiCheckProgress? = null,
    @SerialName("last_check_started") val lastCheckStarted: String? = null,
    @SerialName("last_check_finished") val lastCheckFinished: String? = null,
    @SerialName("next_check") val nextCheck: String? = null,
    /** ok, login_failed, blocked, error or stopped */
    @SerialName("last_result") val lastResult: String? = null,
    val message: String? = null,
    @SerialName("login_ok") val loginOk: Boolean? = null,
    val counts: JrwiCounts = JrwiCounts(),
    val disk: JrwiDisk = JrwiDisk(),
    /**
     * Work between checks, such as timing transcripts (v0.23), or null. It isn't a check: [running]
     * stays false, and a check can start meanwhile.
     */
    val background: JrwiBackground? = null,
)

/** What the archiver does between checks (v0.23), worded for people as a check's [JrwiStatus]. */
@Serializable
data class JrwiBackground(
    val step: String? = null,
    val phase: String? = null,
    val detail: String? = null,
    val progress: JrwiCheckProgress? = null,
)

/**
 * [done] of [total] in the current step; the one being worked on is number done + 1. [current] is
 * how far the file downloading now has got, from 0 to 1 (v0.6), and [unit] what's counted: post,
 * episode or page (v0.16).
 */
@Serializable
data class JrwiCheckProgress(
    val done: Int? = null,
    val total: Int? = null,
    val current: Double? = null,
    val unit: String? = null,
)

@Serializable
data class JrwiCounts(
    val items: Int = 0,
    val archived: Int = 0,
    val locked: Int = 0,
    val problems: Int = 0,
)

@Serializable
data class JrwiDisk(
    @SerialName("archive_bytes") val archiveBytes: Long? = null,
    @SerialName("free_bytes") val freeBytes: Long? = null,
)

/** Something that happened on the archiver: new_item, check_failed or login_failed. */
@Serializable
data class JrwiEvent(
    /** A number that only goes up (v0.33), for `after`; null from older archivers. */
    val id: Long? = null,
    val type: String,
    val at: String,
    @SerialName("post_id") val postId: Long? = null,
    val title: String? = null,
    val message: String? = null,
    /** What the event carries beyond its post and message (v0.34), on the types that have it */
    val data: JsonObject? = null,
) {
    /** [data] of a `files_changed` event; null for other types. */
    val filesChanged: JrwiFilesChanged?
        get() = if (type == JrwiEventType.FILES_CHANGED) readData() else null

    /** [data] of a `transcript_changed` event; null for other types. */
    val transcriptChange: JrwiTranscriptChange?
        get() = if (type == JrwiEventType.TRANSCRIPT_CHANGED) readData() else null

    /** [data] of a `rolled_changed` event (v0.36); null for other types. */
    val rolledChange: JrwiRolledChange?
        get() = if (type == JrwiEventType.ROLLED_CHANGED) readData() else null

    /** [data] of a `job_*` event; null for other types. */
    val job: JrwiJobEvent?
        get() = if (type.startsWith("job_")) readData() else null

    private inline fun <reified T> readData(): T? {
        val data = data ?: return null
        return try {
            eventDataJson.decodeFromJsonElement<T>(data)
        } catch (_: Exception) {
            null
        }
    }
}

// For reading an event's data, which may carry fields this version doesn't know
private val eventDataJson = Json {
    ignoreUnknownKeys = true
    explicitNulls = false
    coerceInputValues = true
}

/**
 * What a `files_changed` event says: paths relative to Jellyfin's folder, each `created`,
 * `modified` or `deleted`. With [all], too many to list: the whole folder changed.
 */
@Serializable
data class JrwiFilesChanged(
    val all: Boolean = false,
    val count: Int = 0,
    val paths: List<JrwiChangedPath> = emptyList(),
)

@Serializable data class JrwiChangedPath(val path: String, val change: String = "modified")

/**
 * What a `transcript_changed` event says. [why] is `read` (read again), `timed` (a new timing in
 * use) or `shift` (moved on its admin page).
 */
@Serializable
data class JrwiTranscriptChange(
    @SerialName("item_id") val itemId: Long,
    val why: String? = null,
    val aligned: Boolean? = null,
)

/**
 * What a `job_*` event says about an episode to be heard: [by] and [until] on a claim (`server` and
 * null for the archiver's own hearing), [by] on a release, [model], [source] (`server` or `pc`) and
 * [replaced] once it's heard.
 */
@Serializable
data class JrwiJobEvent(
    @SerialName("item_id") val itemId: Long,
    val by: String? = null,
    val until: String? = null,
    val model: String? = null,
    val source: String? = null,
    val replaced: Boolean? = null,
)

/**
 * A progress save as the archiver's stream tells it (v0.34): the item, and what the save left the
 * archive holding, in the timeline of the post it was saved to.
 */
@Serializable
data class JrwiProgressSaved(
    @SerialName("item_id") val itemId: Long,
    @SerialName("post_id") val postId: Long? = null,
    val position: Double = 0.0,
    val duration: Double? = null,
    val finished: Boolean = false,
    @SerialName("updated_at") val updatedAt: String? = null,
    val device: String? = null,
    val player: String? = null,
) {
    val progress: JrwiProgress
        get() = JrwiProgress(postId, position, duration, finished, updatedAt, device, player)
}

/** What following the archiver brings, in order. */
sealed interface JrwiUpdate {
    /** Connected (again); [lastId] is the newest event at that moment. */
    data class Ready(val lastId: Long?) : JrwiUpdate

    /** An event, in order, once. */
    data class Event(val event: JrwiEvent) : JrwiUpdate

    /**
     * A progress save, by an app or the web app. Not kept: one missed while away is read with `GET
     * /api/progress/{postId}`.
     */
    data class Progress(val saved: JrwiProgressSaved) : JrwiUpdate

    /** What a check or the background is doing, at most every 2 seconds. Not kept. */
    data class Status(val status: JrwiStatus) : JrwiUpdate

    /**
     * The stream can't be held (an older archiver, or 16 streams already open); events now come by
     * asking every half minute until it can. Progress and the status don't come this way.
     */
    data object Polling : JrwiUpdate
}

@Serializable internal data class JrwiReady(@SerialName("last_id") val lastId: Long? = null)

/**
 * The site's private podcast feed as the archiver reads it, as its admin page shows it: whether
 * it's set up, when it was last read and what it had, and the last check a new episode in it
 * started.
 */
@Serializable
data class JrwiPodcast(
    @SerialName("set_up") val setUp: Boolean = false,
    @SerialName("last_read") val lastRead: String? = null,
    val ok: Boolean = true,
    val error: String? = null,
    val title: String? = null,
    /** Episodes in the feed. */
    val count: Int = 0,
    /** Of those, the ones that are posts in the archive. */
    val matched: Int = 0,
    /** Of those, the ones that say the time of day they came out. */
    @SerialName("with_time") val withTime: Int = 0,
    /** How often it's read between checks, or null when reading it is off. */
    @SerialName("every_minutes") val everyMinutes: Int? = null,
    @SerialName("last_trigger") val lastTrigger: JrwiPodcastTrigger? = null,
    /** The newest episodes in it. */
    val latest: List<JrwiPodcastEpisode> = emptyList(),
)

/** The last check a new episode in the podcast feed started, and for which episodes. */
@Serializable data class JrwiPodcastTrigger(val at: String, val titles: List<String> = emptyList())

@Serializable
data class JrwiPodcastEpisode(
    val title: String,
    val published: String? = null,
    @SerialName("post_id") val postId: Long? = null,
    val duration: Double? = null,
)

/** A post that couldn't be fully saved, and why. */
@Serializable
data class JrwiProblem(
    @SerialName("post_id") val postId: Long,
    val title: String = "",
    val status: String? = null,
    val problems: List<String> = emptyList(),
)

/** The files of a post or of all an item's versions (v0.15). */
@Serializable data class JrwiPostFiles(val files: List<JrwiPostFile> = emptyList())

/**
 * One file a post carries, for the file inspector (v0.15). [type] says how to show it: `image`,
 * `audio`, `video`, `pdf`, `table`, `document`, `text`, `archive`, `youtube`, `link` or `other`.
 */
@Serializable
data class JrwiPostFile(
    val name: String = "",
    /** `video`, `audio`, `document`, `attachment`, `image`, `thumbnail` or `link`. */
    val role: String = "",
    val type: String = "other",
    val mime: String? = null,
    val size: Long? = null,
    /** Where the file is, or null for what isn't saved (`youtube`, `link`). */
    val url: String? = null,
    /** The file's path under /files/, or null for the video and for what isn't saved. */
    val path: String? = null,
    @SerialName("post_id") val postId: Long? = null,
    /** Where it was saved from, such as a Google Docs link, or a `link` entry's address. */
    val source: String? = null,
    val saved: Boolean = true,
    /** The Preview address, for `pdf`, `table`, `document`, `text` and `archive`. */
    val preview: String? = null,
    val duration: Double? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
)

/**
 * What's inside a file, from the archiver's preview (v0.15); which fields are set goes by [type].
 */
@Serializable
data class JrwiPreview(
    val name: String = "",
    val type: String = "other",
    val mime: String? = null,
    val size: Long? = null,
    val url: String? = null,
    /** For a PDF: how many pages, and the address of one as a picture, with {n} for its number. */
    val pages: Int? = null,
    @SerialName("page_url") val pageUrl: String? = null,
    val sheets: List<JrwiSheet> = emptyList(),
    val blocks: List<JrwiBlock> = emptyList(),
    val text: String? = null,
    /** For text: `plain`, `markdown`, `subtitles`, `json` or `html`, all shown as text. */
    val format: String? = null,
    val entries: List<JrwiArchiveEntry> = emptyList(),
    val truncated: Boolean = false,
    /** Why a table, document or zip can't be shown. */
    val note: String? = null,
)

@Serializable
data class JrwiSheet(
    val name: String = "",
    val rows: List<List<String>> = emptyList(),
    val truncated: Boolean = false,
)

/** A piece of a Word or PowerPoint file: `heading`, `paragraph`, `item` (of a list) or `row`. */
@Serializable
data class JrwiBlock(
    val kind: String = "paragraph",
    val level: Int? = null,
    val text: String? = null,
    val cells: List<String> = emptyList(),
)

@Serializable
data class JrwiArchiveEntry(
    val name: String = "",
    val size: Long? = null,
    val folder: Boolean = false,
)

/**
 * An episode to continue: the item, and its progress in the timeline of the version played last,
 * whose post ID says which version that was.
 */
@Serializable data class JrwiContinue(val item: JrwiItem, val progress: JrwiProgress)

@Serializable data class JrwiContinueList(val items: List<JrwiContinue> = emptyList())

/**
 * One show's entry in Up next (v0.38): what follows the last episode finished in its Episodes, its
 * Just Rolled With It first when one is meant to follow that episode and isn't watched.
 */
@Serializable
data class JrwiUpNext(
    /** The show's ID. */
    val show: String,
    /** `rolled` (the Rolled meant to follow [after]) or `next` (the next episode). */
    val reason: String = REASON_NEXT,
    /** The item as in lists, with its progress; locked, with no media, above the user's tier. */
    val item: JrwiItem,
    /** The item finished before it. */
    val after: Long? = null,
    /**
     * `video` or `audio`: the version to open, the one played last in the show; null when locked.
     */
    val version: String? = null,
    /** That version's post, which a card opens. */
    @SerialName("post_id") val postId: Long? = null,
    /** The newest progress save on the show's episodes, which the list is ordered by. */
    @SerialName("last_watched") val lastWatched: String? = null,
) {
    val rolled: Boolean
        get() = reason == REASON_ROLLED

    companion object {
        const val REASON_NEXT = "next"
        const val REASON_ROLLED = "rolled"
    }
}

@Serializable data class JrwiUpNextList(val items: List<JrwiUpNext> = emptyList())

/** The site's look (v0.39): what an app needs to dress its JRWI pages as the site does. */
@Serializable
data class JrwiSite(
    /** The site's logo, or null before the archiver's first check. */
    val logo: String? = null,
    /** The picture the site lays under its pages, or null when none is saved. */
    val background: JrwiSiteBackground? = null,
    /** Whether the archiver's web app shows [background]; an app can follow it. */
    @SerialName("background_on") val backgroundOn: Boolean = false,
)

/**
 * The picture under the site's pages (JRWI's dice pattern), laid over the page colour `#111320`.
 * [url] doesn't change while the picture doesn't, so it can be kept. [repeat], [position] and
 * [size] are how the site places it, as CSS writes them (on JRWI's: `repeat`, `top center`,
 * `contain`).
 */
@Serializable
data class JrwiSiteBackground(
    val url: String,
    /** The picture's own width and height in pixels, or null when they couldn't be read. */
    val width: Int? = null,
    val height: Int? = null,
    val repeat: String = "repeat",
    val position: String = "top center",
    val size: String = "auto",
    /** Where the site has it. */
    val source: String? = null,
)

/** One of the site's tags, with how many of the archive's posts carry it. Suggested. */
@Serializable data class JrwiTagCount(val name: String, val count: Int = 0)

/**
 * What the archive holds beyond its lists, for the archiver page's numbers. Suggested to the
 * archiver as `GET /api/stats`; every part can be missing.
 */
@Serializable
data class JrwiStats(
    /** The last checks, newest first. */
    val checks: List<JrwiCheckRun> = emptyList(),
    /** The archive's files by type and extension, as its Admin > Files page counts them. */
    val files: List<JrwiFileCount> = emptyList(),
    val comments: JrwiCommentStats? = null,
)

@Serializable
data class JrwiCheckRun(
    val started: String? = null,
    val finished: String? = null,
    /** ok, login_failed, blocked, error or stopped */
    val result: String? = null,
    val message: String? = null,
    /** Posts that were new to the archive. */
    @SerialName("new_items") val newItems: Int = 0,
    /** Posts saved, new or changed. */
    val archived: Int = 0,
)

@Serializable
data class JrwiFileCount(
    val type: String = "other",
    val ext: String = "",
    val count: Int = 0,
    val bytes: Long = 0,
)

@Serializable
data class JrwiCommentStats(
    /** Every comment and reply. */
    val total: Int = 0,
    val replies: Int = 0,
    /** How many members commented. */
    val commenters: Int = 0,
    /** Those who commented most, most first. */
    val top: List<JrwiCommenter> = emptyList(),
)

@Serializable
data class JrwiCommenter(
    /** The member's ID on the site (v0.18), or null. */
    val id: String? = null,
    val name: String = "",
    val avatar: String? = null,
    val color: String? = null,
    val badges: List<JrwiBadge> = emptyList(),
    val count: Int = 0,
    /** Likes on all their comments. */
    val likes: Int = 0,
)

/**
 * What can follow an episode (v0.36, `rolled`), from `GET /api/items/{postId}/after`: its Just
 * Rolled With It items, with [JrwiItem.afterThis] on the one meant to be watched now, and [next],
 * the next episode in the show's Episodes, or null after the last or when the item isn't an
 * episode.
 */
@Serializable
data class JrwiAfter(
    @SerialName("item_id") val itemId: Long,
    val rolled: List<JrwiItem> = emptyList(),
    val next: JrwiItem? = null,
) {
    /** The Rolled to offer now, oldest first: those whose last episode is this one. */
    val rolledNow: List<JrwiItem>
        get() = rolled.filter { it.afterThis }
}

/** Every Just Rolled With It match (v0.36), from `GET /api/rolled`, oldest Rolled first. */
@Serializable data class JrwiRolledLinks(val links: List<JrwiRolledLink> = emptyList())

/** A Just Rolled With It item and the item IDs of the episodes it's about, in episode order. */
@Serializable data class JrwiRolledLink(val rolled: Long, val episodes: List<Long> = emptyList())

/** A `rolled_changed` event's data (v0.36): the Rolled, its episodes now, and before. */
@Serializable
data class JrwiRolledChange(
    @SerialName("item_id") val itemId: Long,
    val covers: List<Long> = emptyList(),
    val before: List<Long> = emptyList(),
)
