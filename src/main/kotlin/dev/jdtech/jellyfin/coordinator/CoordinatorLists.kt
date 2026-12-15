package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaChannel
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Contract v0.7: phase 4's lists. The videos and channels in them are TubeArchivist's own objects.

/** A page of the videos TubeArchivist marks removed from YouTube, newest published first. */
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
)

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

/** What a `video_removed` event says: a video found removed from YouTube since the last read. */
@Serializable
data class CoordinatorRemovedVideo(
    @SerialName("youtube_id") val youtubeId: String,
    val title: String? = null,
    @SerialName("channel_id") val channelId: String? = null,
    val channel: String? = null,
    val published: String? = null,
)
