package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaPlaylist
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A TubeArchivist playlist with its downloaded [videos] in the playlist's order (v0.19). The videos
 * have what a list shows of them and the coordinator's place and mark, not their description. One
 * TubeArchivist didn't give has only its ID and title.
 */
@Serializable
data class CoordinatorPlaylist(val playlist: TaPlaylist, val videos: List<TaVideo> = emptyList())

@Serializable data class CoordinatorPlaylistList(val playlists: List<TaPlaylist> = emptyList())

/** What a change to one of TubeArchivist's own playlists came to (v0.19). */
@Serializable
data class CoordinatorPlaylistChanged(
    /** The playlist as it is afterwards; null once it's deleted, or while [pending]. */
    val playlist: TaPlaylist? = null,
    /** False when only some of it went through; [error] says what went wrong. */
    val complete: Boolean = true,
    val error: String? = null,
    /**
     * The change takes longer than the coordinator lets a request wait. It carries on, and a
     * `playlist_changed` event tells when it's done.
     */
    val pending: Boolean = false,
    /** The videos TubeArchivist doesn't have, which weren't added. */
    @SerialName("not_added") val notAdded: List<String> = emptyList(),
    /** The ID the playlist had before it was renamed. */
    @SerialName("old_id") val oldId: String? = null,
)

/** Where videos added to a playlist go. */
sealed interface CoordinatorPlaylistPlace {
    data object End : CoordinatorPlaylistPlace

    /** Right after the video [videoId], or at the top for null. */
    data class After(val videoId: String?) : CoordinatorPlaylistPlace
}

/**
 * What a `playlist_changed` event says (v0.19), one for each change however many videos it took.
 */
@Serializable
data class CoordinatorPlaylistEvent(
    @SerialName("playlist_id") val playlistId: String? = null,
    /** One of [MADE], [CHANGED], [RENAMED] and [DELETED] */
    val what: String? = null,
    /** A renamed playlist's new ID, or null when the rename didn't happen. */
    @SerialName("new_id") val newId: String? = null,
    /** The device that asked for it. */
    val device: String? = null,
    val complete: Boolean = true,
    val error: String? = null,
) {
    companion object {
        const val MADE = "made"
        const val CHANGED = "changed"
        const val RENAMED = "renamed"
        const val DELETED = "deleted"
    }
}
