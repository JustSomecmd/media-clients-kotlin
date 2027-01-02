package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaUnavailableReason
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Contract v0.7: phase 4's lists. The videos and channels in them are TubeArchivist's own objects.

/**
 * A page of the videos that can't be watched on YouTube any more, newest published first, each with
 * the reason in [TaVideo.unavailable]. A coordinator without [CoordinatorFeature.REMOVED_CHECKED]
 * gives every video TubeArchivist marks removed, and no reasons.
 */
@Serializable
data class CoordinatorRemoved(
    val videos: List<TaVideo> = emptyList(),
    /** How many there are in all */
    val total: Int = 0,
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 0,
    /** Whether a later page has any */
    val more: Boolean = false,
    /** When the list was last read whole; null before the first read, when an app looks itself */
    val indexed: String? = null,
    /**
     * How many more TubeArchivist marks removed that YouTube hasn't been asked about yet (v0.24).
     * They're not in [videos] or [total].
     */
    val checking: Int = 0,
    /**
     * How much there is of each reason, whatever kind was asked for (v0.28,
     * [CoordinatorFeature.REMOVED_KINDS]), by its name in [TaUnavailableReason]; empty from an
     * older coordinator.
     */
    val counts: Map<String, CoordinatorRemovedCount> = emptyMap(),
) {
    /** What's removed, private or gone with its account, added up; members only isn't in it. */
    val unavailable: CoordinatorRemovedCount
        get() =
            counts
                .filterKeys { TaUnavailableReason.of(it) != TaUnavailableReason.MEMBERS_ONLY }
                .values
                .fold(CoordinatorRemovedCount()) { sum, count -> sum + count }

    /** What's for a channel's members. */
    val membersOnly: CoordinatorRemovedCount
        get() = counts[TaUnavailableReason.MEMBERS_ONLY.value] ?: CoordinatorRemovedCount()
}

/** Videos, their size in bytes and their playing time in seconds. */
@Serializable
data class CoordinatorRemovedCount(
    val videos: Int = 0,
    @SerialName("media_size") val mediaSize: Long = 0,
    val duration: Double = 0.0,
) {
    operator fun plus(other: CoordinatorRemovedCount) =
        CoordinatorRemovedCount(
            videos + other.videos,
            mediaSize + other.mediaSize,
            duration + other.duration,
        )
}

/** Which videos of [CoordinatorRemoved] to ask for (v0.28). */
enum class CoordinatorRemovedKind(val value: String) {
    /** Removed, private, or gone with the channel's account. */
    UNAVAILABLE("unavailable"),
    /** On YouTube still, for the channel's members. */
    MEMBERS_ONLY("members_only"),
}

/**
 * Watch Later as the coordinator last read it: the custom playlist named "Watch Later", or null
 * [playlistId] and nothing counted without one. [total] counts the playlist's downloaded videos,
 * and [unwatched] those not marked watched, partly watched ones included.
 */
@Serializable
data class CoordinatorWatchLater(
    @SerialName("playlist_id") val playlistId: String? = null,
    val name: String? = null,
    val total: Int = 0,
    val unwatched: Int = 0,
    /** When it was read; not on the `watch_later_changed` event */
    val checked: String? = null,
)

/** A channel picked at random, with its newest videos. */
@Serializable
data class CoordinatorFeaturedChannel(
    val channel: TaChannel,
    val videos: List<TaVideo> = emptyList(),
)

@Serializable
data class CoordinatorFeatured(
    val channels: List<CoordinatorFeaturedChannel> = emptyList(),
    /** The seed the pick was made with, the same one picking the same channels */
    val seed: String? = null,
)

/**
 * What one channel's downloaded videos come to on TubeArchivist (contract v0.10): [mediaSize] in
 * bytes, [videos] and [duration] in seconds, 0 for a channel with nothing downloaded, and
 * TubeArchivist's own [channel] object, or null for a channel only its videos name.
 */
@Serializable
data class CoordinatorChannelSize(
    @SerialName("channel_id") val channelId: String,
    val name: String? = null,
    @SerialName("media_size") val mediaSize: Long = 0,
    val videos: Int = 0,
    val duration: Double = 0.0,
    /**
     * The channel's YouTube subscribers as TubeArchivist read them (coordinator 0.14.0), or null
     * when not known.
     */
    val subscribers: Long? = null,
    /**
     * True when [subscribers] is the last count above 0 the coordinator read, kept while
     * TubeArchivist says 0 (coordinator 0.18.0), as of [subscribersAsOf].
     */
    @SerialName("subscribers_kept") val subscribersKept: Boolean = false,
    @SerialName("subscribers_as_of") val subscribersAsOf: String? = null,
    /**
     * When the channel's newest video was downloaded, in seconds since 1970, or null with nothing
     * downloaded (v0.14).
     */
    @SerialName("newest_download") val newestDownload: Long? = null,
    val channel: TaChannel? = null,
    /** The topic the channel was put in, or null (v0.22). */
    @SerialName("topic_id") val topicId: String? = null,
    /** Pinned to the Channels tab (v0.22). */
    val pinned: Boolean = false,
    /**
     * Whether it's on the Channels tab (v0.22): subscribed to, pinned, or in no topic with enough
     * videos. Null from a coordinator without topics.
     */
    val listed: Boolean? = null,
)

/** All the channels' downloaded sizes summed. */
@Serializable
data class CoordinatorChannelSizesTotal(
    @SerialName("media_size") val mediaSize: Long = 0,
    val videos: Int = 0,
    val duration: Double = 0.0,
)

/**
 * Every channel TubeArchivist has with its downloaded size, in the order asked for, and when the
 * coordinator last read them whole ([indexed], null before its first read, when an app should look
 * for itself).
 */
@Serializable
data class CoordinatorChannelSizes(
    val channels: List<CoordinatorChannelSize> = emptyList(),
    val total: CoordinatorChannelSizesTotal = CoordinatorChannelSizesTotal(),
    val indexed: String? = null,
)

/**
 * What a `video_removed` event says: a video that can't be watched on YouTube any more. [reason]
 * and [words] are as in [TaVideo.unavailable] (v0.24), null from an older coordinator.
 */
@Serializable
data class CoordinatorRemovedVideo(
    @SerialName("youtube_id") val youtubeId: String,
    val title: String? = null,
    @SerialName("channel_id") val channelId: String? = null,
    val channel: String? = null,
    val published: String? = null,
    val reason: String? = null,
    val words: String? = null,
    /**
     * What it was before (v0.28): `members_only` for one that was told of as that and is gone only
     * now; null the first time a video is told of.
     */
    val was: String? = null,
) {
    /** One without a reason counts as removed. */
    val why: TaUnavailableReason
        get() = TaUnavailableReason.of(reason)
}

/**
 * Every video TubeArchivist holds for a channel (contract v0.17), newest published first: their
 * YouTube IDs only. [indexed] is when the coordinator last read TubeArchivist's videos whole, null
 * before its first read, when an app looks itself. A channel the coordinator doesn't know has none.
 */
@Serializable
data class CoordinatorChannelVideos(
    @SerialName("channel_id") val channelId: String = "",
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    val total: Int = 0,
    val indexed: String? = null,
)
