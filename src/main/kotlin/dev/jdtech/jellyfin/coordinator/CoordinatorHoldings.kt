package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Contract v0.9: phase 6, downloads across devices.

/** One of the archiver's own downloads a device holds: an item's post, as video or audio. */
@Serializable
data class CoordinatorJrwiHolding(
    @SerialName("item_id") val itemId: Long,
    @SerialName("post_id") val postId: Long,
    /** [VIDEO] or [AUDIO] */
    val kind: String,
) {
    companion object {
        const val VIDEO = "video"
        const val AUDIO = "audio"
    }
}

/**
 * What a device has downloaded, its whole list: the archiver's own downloads, TubeArchivist videos
 * (through TubeArchivist or their Jellyfin copy) and Jellyfin's own movies and episodes. [updated]
 * is when the coordinator was last given it, in its answers.
 */
@Serializable
data class CoordinatorHoldings(
    val jrwi: List<CoordinatorJrwiHolding> = emptyList(),
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    @SerialName("jellyfin_ids") val jellyfinIds: List<String> = emptyList(),
    val updated: String? = null,
)

/** What a holdings answer is about: one of the three set. */
@Serializable
data class CoordinatorHeldThing(
    @SerialName("youtube_id") val youtubeId: String? = null,
    @SerialName("jellyfin_id") val jellyfinId: String? = null,
    @SerialName("jrwi_item") val jrwiItem: Long? = null,
)

/** Another device holding something: its name, which versions of a JRWI item, and when it said. */
@Serializable
data class CoordinatorHolder(
    val device: String,
    /** For a JRWI item, `video` and/or `audio`; empty for the others */
    val kinds: List<String> = emptyList(),
    /** When that device last sent its list */
    val updated: String? = null,
)

/** The other devices holding [target], not the one asking. */
@Serializable
data class CoordinatorHeldElsewhere(
    @SerialName("for") val target: CoordinatorHeldThing = CoordinatorHeldThing(),
    val devices: List<CoordinatorHolder> = emptyList(),
)

@Serializable
internal data class CoordinatorHeldElsewhereList(
    val holdings: List<CoordinatorHeldElsewhere> = emptyList()
)

@Serializable
internal data class CoordinatorOthersRequest(
    @SerialName("youtube_ids") val youtubeIds: List<String> = emptyList(),
    @SerialName("jellyfin_ids") val jellyfinIds: List<String> = emptyList(),
    @SerialName("jrwi_items") val jrwiItems: List<Long> = emptyList(),
)

/**
 * A `held_video_handed_over` event, made for a device whose list holds the item as video: the
 * archiver deleted the archived video [postId] of item [itemId], as TubeArchivist has it from
 * YouTube as [youtubeId] (null only if the coordinator couldn't tell).
 */
@Serializable
data class CoordinatorHeldHandOver(
    @SerialName("item_id") val itemId: Long,
    @SerialName("post_id") val postId: Long? = null,
    @SerialName("youtube_id") val youtubeId: String? = null,
    val title: String? = null,
    @SerialName("archiver_event") val archiverEvent: Long? = null,
)

/** One episode in a `held_transcript_changed` event, with the archiver's `why` and `aligned`. */
@Serializable
data class CoordinatorTranscriptChange(
    @SerialName("item_id") val itemId: Long,
    val why: String? = null,
    val aligned: Boolean? = null,
)

/**
 * A `held_transcript_changed` event, made for a device holding the items: their transcripts or
 * timing changed. Changes within a minute come as one event, at most 50 items.
 */
@Serializable
data class CoordinatorHeldTranscripts(
    @SerialName("item_ids") val itemIds: List<Long> = emptyList(),
    val items: List<CoordinatorTranscriptChange> = emptyList(),
)
