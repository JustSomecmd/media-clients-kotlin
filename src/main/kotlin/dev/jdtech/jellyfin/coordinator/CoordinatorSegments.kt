package dev.jdtech.jellyfin.coordinator

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A part of a TubeArchivist video marked by hand to be skipped, beside SponsorBlock's own, in
 * seconds. The app makes its [id], so a mark that's sent twice is one segment. [category] is one of
 * SponsorBlock's ([CATEGORIES]).
 */
@Serializable
data class CoordinatorSegment(
    val id: String,
    val start: Double,
    val end: Double,
    val category: String,
    /** The device it was marked or last changed on, and when */
    val device: String? = null,
    val changed: String? = null,
) {
    companion object {
        const val SPONSOR = "sponsor"

        /** SponsorBlock's categories that can be skipped, the usual ones first. */
        val CATEGORIES =
            listOf(
                SPONSOR,
                "selfpromo",
                "interaction",
                "intro",
                "outro",
                "preview",
                "filler",
                "music_offtopic",
            )
    }
}

/** A video's segments marked by hand, by where they start. */
@Serializable
data class CoordinatorVideoSegments(
    @SerialName("youtube_id") val youtubeId: String = "",
    val segments: List<CoordinatorSegment> = emptyList(),
)

/** `GET /api/segments?youtube_ids=`'s answer: the videos that have any. */
@Serializable
internal data class CoordinatorSegmentsOfMany(
    val videos: List<CoordinatorVideoSegments> = emptyList()
)

/** [data] of a `segments_changed` event: the video whose segments [device] changed. */
@Serializable
data class CoordinatorSegmentsChange(
    @SerialName("youtube_id") val youtubeId: String,
    val device: String? = null,
)
