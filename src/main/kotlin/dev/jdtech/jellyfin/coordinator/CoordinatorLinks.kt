package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Contract v0.3: the link table (`/api/links`) and UnifiedPush (`/api/push`).

/** What to ask `/api/links` about: any mix of the three, up to 100 in all. */
@Serializable
data class CoordinatorLinksQuery(
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    @SerialName("jellyfin_ids") val jellyfinIds: List<String> = emptyList(),
    @SerialName("jrwi_posts") val jrwiPosts: List<Long> = emptyList(),
) {
    val size: Int
        get() = youtubeIds.size + jellyfinIds.size + jrwiPosts.size

    // In parts of at most [size] each, keeping the order: YouTube IDs, Jellyfin IDs, then posts
    internal fun chunked(size: Int): List<CoordinatorLinksQuery> {
        if (this.size <= size) return listOf(this)
        val items =
            youtubeIds.map { CoordinatorLinkFor(youtubeId = it) } +
                jellyfinIds.map { CoordinatorLinkFor(jellyfinId = it) } +
                jrwiPosts.map { CoordinatorLinkFor(jrwiPost = it) }
        return items.chunked(size).map { part ->
            CoordinatorLinksQuery(
                part.mapNotNull { it.youtubeId },
                part.mapNotNull { it.jellyfinId },
                part.mapNotNull { it.jrwiPost },
            )
        }
    }
}

/** The answer of `/api/links`: one link per thing asked, in the order asked. */
@Serializable
data class CoordinatorLinks(
    val links: List<CoordinatorLink> = emptyList(),
    val indexed: CoordinatorLinksIndexed = CoordinatorLinksIndexed(),
)

/**
 * When the coordinator last read each server whole. While one is null, an app keeps its own lookup
 * for that server, as the contract asks.
 */
@Serializable
data class CoordinatorLinksIndexed(val jellyfin: String? = null, val jrwi: String? = null)

/** What one video or episode is on TubeArchivist, Jellyfin and the JRWI archiver. */
@Serializable
data class CoordinatorLink(
    /** Which thing asked this link answers */
    @SerialName("for") val asked: CoordinatorLinkFor = CoordinatorLinkFor(),
    /** The YouTube video it is or has; null when there's none */
    @SerialName("youtube_id") val youtubeId: String? = null,
    /** Set when TubeArchivist has the video */
    val tubearchivist: CoordinatorTaLink? = null,
    /** Every Jellyfin item for it */
    val jellyfin: List<CoordinatorJellyfinLink> = emptyList(),
    /** The archiver's item with all its posts */
    val jrwi: CoordinatorJrwiLink? = null,
    /** Only when a Jellyfin series was asked */
    val series: CoordinatorSeriesLink? = null,
) {
    /** Whether no server knows it */
    val isEmpty: Boolean
        get() = youtubeId == null && tubearchivist == null && jellyfin.isEmpty() && jrwi == null

    /** Jellyfin's copy of TubeArchivist's video, if it has one */
    val jellyfinFromTa: CoordinatorJellyfinLink?
        get() = jellyfin.firstOrNull { it.source == CoordinatorJellyfinLink.SOURCE_TA }

    /** Jellyfin's copy of the archiver's video, if it has one */
    val jellyfinFromJrwi: CoordinatorJellyfinLink?
        get() = jellyfin.firstOrNull { it.source == CoordinatorJellyfinLink.SOURCE_JRWI }
}

/** One of `youtube_id`, `jellyfin_id` or `jrwi_post`: what a link was asked for. */
@Serializable
data class CoordinatorLinkFor(
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("jellyfin_id") val jellyfinId: String? = null,
    @SerialName("jrwi_post") val jrwiPost: Long? = null,
)

@Serializable
data class CoordinatorTaLink(
    @SerialName("youtube_id") val youtubeId: String,
    @SerialName("channel_id") val channelId: String? = null,
    /**
     * TubeArchivist's own path to the video's thumbnail, its `vid_thumb_url` (v0.18), to fetch from
     * TubeArchivist with the app's own token; null when the coordinator doesn't know it
     */
    @SerialName("thumb_url") val thumbUrl: String? = null,
)

@Serializable
data class CoordinatorJellyfinLink(
    /** Jellyfin's item ID, without dashes as Jellyfin's API gives it */
    val id: String,
    val type: String? = null,
    val name: String? = null,
    @SerialName("series_id") val seriesId: String? = null,
    /** [SOURCE_TA] or [SOURCE_JRWI]: whose file it is */
    val source: String? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("jrwi_post") val jrwiPost: Long? = null,
) {
    companion object {
        const val SOURCE_TA = "tubearchivist"
        const val SOURCE_JRWI = "jrwi"
    }
}

@Serializable
data class CoordinatorJrwiLink(
    @SerialName("item_id") val itemId: Long,
    val show: String? = null,
    val title: String? = null,
    val posts: List<CoordinatorJrwiPostLink> = emptyList(),
)

@Serializable
data class CoordinatorJrwiPostLink(
    @SerialName("post_id") val postId: Long,
    /** `audio`, `video` or `youtube` */
    val version: String? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
    /** Whether the post has an archived video file */
    val archived: Boolean = false,
    /** Whether its archived video was deleted for TubeArchivist's copy */
    @SerialName("handed_over") val handedOver: Boolean = false,
)

@Serializable
data class CoordinatorSeriesLink(
    @SerialName("jellyfin_id") val jellyfinId: String,
    val name: String? = null,
    @SerialName("channel_id") val channelId: String? = null,
    @SerialName("jrwi_show") val jrwiShow: String? = null,
)

/** This device's UnifiedPush registration on the coordinator. */
@Serializable
data class CoordinatorPush(
    val endpoint: String,
    val types: List<String> = emptyList(),
    @SerialName("last_sent") val lastSent: String? = null,
    @SerialName("last_error") val lastError: String? = null,
)

/** The answer of `PUT` and `GET /api/push`. [push] is null when the device has none. */
@Serializable
data class CoordinatorPushState(
    val push: CoordinatorPush? = null,
    /** Every event type the coordinator can push */
    val types: List<String> = emptyList(),
)

@Serializable
internal data class CoordinatorPushRegistration(
    val endpoint: String,
    val p256dh: String,
    val auth: String,
    val types: List<String>? = null,
)

/** A decrypted push message from the coordinator. */
sealed interface CoordinatorPushMessage {
    /** One event, as `GET /api/events` gives it, perhaps [CoordinatorEvent.cut] */
    data class Event(val event: CoordinatorEvent) : CoordinatorPushMessage

    /** Sent by `POST /api/push/test` */
    data object Test : CoordinatorPushMessage
}
