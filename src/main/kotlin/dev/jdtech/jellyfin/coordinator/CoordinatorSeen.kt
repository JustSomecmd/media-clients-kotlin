package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Every channel with unseen videos (`GET /api/seen/channels`, v0.12): videos downloaded after
 * [since] whose page no device has opened. Channels with none are left out. [indexed] is when
 * TubeArchivist's downloads were last read, or null before the first read.
 */
@Serializable
data class CoordinatorSeenChannels(
    val since: String? = null,
    val indexed: String? = null,
    val unseen: Int = 0,
    val channels: List<CoordinatorSeenChannel> = emptyList(),
)

/** A channel's count of unseen videos. */
@Serializable
data class CoordinatorSeenChannel(
    @SerialName("channel_id") val channelId: String,
    val unseen: Int = 0,
)

/** `POST /api/seen`'s answer: how many of the videos weren't seen yet. */
@Serializable data class CoordinatorSeenMarked(val new: Int = 0)

/** `POST /api/seen/unseen`'s answer: how many of the videos were seen before. */
@Serializable data class CoordinatorUnseenMarked(val changed: Int = 0)

/** `GET /api/seen?youtube_ids=`: which of the videos asked about are seen. */
@Serializable
data class CoordinatorSeenVideos(
    val seen: List<String> = emptyList(),
    val unseen: List<String> = emptyList(),
)

/**
 * [data] of a `seen_changed` event: the videos a device opened ([youtubeIds] at most 200, and
 * [device]), or empty with a null [device] when a read of TubeArchivist changed counts. [channels]
 * holds the new counts of the channels that changed, at most 40.
 */
@Serializable
data class CoordinatorSeenChange(
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    val device: String? = null,
    val channels: List<CoordinatorSeenChannel> = emptyList(),
)
