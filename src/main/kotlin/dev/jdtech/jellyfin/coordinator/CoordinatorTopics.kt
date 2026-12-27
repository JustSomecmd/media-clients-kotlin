package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A topic, which videos of channels that aren't followed are sorted under (contract v0.22). [id]
 * never changes. Unsorted, [UNSORTED], comes in the same shape without a name.
 */
@Serializable
data class CoordinatorTopic(
    val id: String,
    val name: String? = null,
    /** All its videos, those of the channels in it too. */
    val videos: Int = 0,
    val unseen: Int = 0,
    /** The channels put in it whole. */
    val channels: Int = 0,
    /** When its newest video was downloaded, in seconds since 1970, or null while it's empty. */
    @SerialName("newest_download") val newestDownload: Long? = null,
    /** TubeArchivist's paths to the thumbnails of its newest four. */
    val thumbs: List<String> = emptyList(),
) {
    companion object {
        const val UNSORTED = "unsorted"
    }
}

/**
 * From how many downloaded videos a channel is on the Channels tab by itself; never for null, when
 * only those subscribed to or pinned are.
 */
@Serializable
data class CoordinatorTopicRule(@SerialName("channel_videos") val channelVideos: Int? = null)

/** Every topic in the user's order, with Unsorted and the rule. */
@Serializable
data class CoordinatorTopics(
    val topics: List<CoordinatorTopic> = emptyList(),
    val unsorted: CoordinatorTopic = CoordinatorTopic(CoordinatorTopic.UNSORTED),
    val rule: CoordinatorTopicRule = CoordinatorTopicRule(),
    /**
     * When TubeArchivist's videos were last read whole. Null before the first time, when the lists
     * can be short or out of order.
     */
    val indexed: String? = null,
)

/** A channel that was put in a topic whole. */
@Serializable
data class CoordinatorPlacedChannel(
    @SerialName("channel_id") val channelId: String,
    val name: String? = null,
    val videos: Int = 0,
)

/** A topic, and the channels put in it whole, by name. */
@Serializable
data class CoordinatorTopicDetails(
    val topic: CoordinatorTopic,
    val placed: List<CoordinatorPlacedChannel> = emptyList(),
)

/**
 * Where a video in Unsorted may belong: a topic, or for a null [topicId] the [name] a new one could
 * have. Nothing is placed by itself.
 */
@Serializable
data class CoordinatorTopicSuggestion(
    @SerialName("topic_id") val topicId: String? = null,
    val name: String = "",
)

/**
 * A video of a topic: TubeArchivist's own, as in [CoordinatorPlaylist]. [topicBy] is [BY_VIDEO]
 * when it was put there itself, [BY_CHANNEL] when its channel was, and null in Unsorted, where
 * [suggested] may say where it belongs.
 */
data class CoordinatorTopicVideo(
    val video: TaVideo,
    val topicBy: String? = null,
    val suggested: CoordinatorTopicSuggestion? = null,
) {
    companion object {
        const val BY_VIDEO = "video"
        const val BY_CHANNEL = "channel"
    }
}

/**
 * A page of a topic's videos. One deleted a moment ago is left out, so a page can be shorter than
 * [size]: go by [total].
 */
data class CoordinatorTopicVideos(
    val videos: List<CoordinatorTopicVideo>,
    val page: Int,
    val size: Int,
    val total: Int,
    val indexed: String?,
)

/** All of a topic's videos, by ID, in the order asked for. */
@Serializable
data class CoordinatorTopicVideoIds(
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    val total: Int = 0,
    val indexed: String? = null,
)

/** Which topic a video is in, null for none, and whether that's its own or its channel's. */
@Serializable
data class CoordinatorVideoTopic(
    @SerialName("youtube_id") val youtubeId: String,
    @SerialName("topic_id") val topicId: String? = null,
    @SerialName("topic_by") val topicBy: String? = null,
)

/** Which topic a channel is in, and whether it's on the Channels tab ([listed]). */
@Serializable
data class CoordinatorChannelTopic(
    @SerialName("channel_id") val channelId: String,
    @SerialName("topic_id") val topicId: String? = null,
    val pinned: Boolean = false,
    val listed: Boolean = false,
)

/** Where videos and channels are, in the order asked. */
@Serializable
data class CoordinatorTopicsOf(
    val videos: List<CoordinatorVideoTopic> = emptyList(),
    val channels: List<CoordinatorChannelTopic> = emptyList(),
)

/** What putting videos and channels in a topic came to. */
@Serializable
data class CoordinatorPlaced(
    /** The topic as it is afterwards; null for those taken out of theirs. */
    val topic: CoordinatorTopic? = null,
    /** How many moved: 0 for what was there already. */
    val changed: Int = 0,
    /** What isn't the ID of a YouTube video or channel. */
    @SerialName("not_taken") val notTaken: List<String> = emptyList(),
)

/** What a `topics_changed` event says (v0.22), one for a change of many. */
@Serializable
data class CoordinatorTopicsEvent(
    /**
     * One of [MADE], [CHANGED], [DELETED], [PLACED], [PINNED] and [RULE], and [VIDEOS] when
     * downloads, deletions, subscriptions or seen marks changed what's in a topic or its counts.
     */
    val what: String? = null,
    /** Every topic whose videos or counts changed, Unsorted among them. */
    @SerialName("topic_ids") val topicIds: List<String> = emptyList(),
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    /** Those placed or pinned, and every channel that came to the Channels tab or left it. */
    @SerialName("channel_ids") val channelIds: List<String> = emptyList(),
    /** The device that asked for it, or null for what changed by itself. */
    val device: String? = null,
) {
    companion object {
        const val MADE = "made"
        const val CHANGED = "changed"
        const val DELETED = "deleted"
        const val PLACED = "placed"
        const val PINNED = "pinned"
        const val RULE = "rule"
        const val VIDEOS = "videos"
    }
}

/** An answer with a topic alone in it. */
@Serializable internal data class CoordinatorTopicAnswer(val topic: CoordinatorTopic)

/** The answer to a change of the rule. */
@Serializable
internal data class CoordinatorTopicRuleAnswer(
    val rule: CoordinatorTopicRule = CoordinatorTopicRule()
)
