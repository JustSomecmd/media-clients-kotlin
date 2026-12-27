package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.Serializable

/**
 * What a search found (contract v0.23): each kind the best first, those with a typo in what was
 * typed ([CoordinatorFound.near]) after all the others.
 */
data class CoordinatorSearch(
    val channels: List<CoordinatorFound<CoordinatorChannelSize>> = emptyList(),
    val playlists: List<CoordinatorFound<TaPlaylist>> = emptyList(),
    /** One page of them. */
    val videos: List<CoordinatorFound<TaVideo>> = emptyList(),
    /** How many there are of each kind in all; 0 for one that wasn't asked for. */
    val total: CoordinatorSearchCounts = CoordinatorSearchCounts(),
    /** How many of those fit as typed. */
    val exact: CoordinatorSearchCounts = CoordinatorSearchCounts(),
    /**
     * When TubeArchivist's videos were last read whole. Null until their titles were kept once,
     * when an app goes on asking TubeArchivist.
     */
    val indexed: String? = null,
)

/** Something found, [near] when only by forgiving a typo. */
data class CoordinatorFound<T>(val item: T, val near: Boolean = false)

@Serializable
data class CoordinatorSearchCounts(
    val channels: Int = 0,
    val playlists: Int = 0,
    val videos: Int = 0,
)
