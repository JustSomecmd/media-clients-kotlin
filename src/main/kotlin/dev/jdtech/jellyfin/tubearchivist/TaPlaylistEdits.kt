package dev.jdtech.jellyfin.tubearchivist

import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/** The moves TubeArchivist has for a video in one of its own playlists. */
internal enum class TaPlaylistMove {
    UP,
    DOWN,
    TOP,
    BOTTOM,
}

/**
 * Moves a video in one of TubeArchivist's own playlists to right after [after], or to the top for
 * null, in as few requests as its moves allow: TubeArchivist only moves a video by one place, or to
 * either end.
 *
 * Moving by one place steps over watched videos when the token's user hides them, so a step that
 * goes anywhere else is given up for moving to an end, which always does what it says.
 *
 * Answers the playlist as it is afterwards. Nothing is moved when the playlist doesn't have both
 * videos, as TubeArchivist would move another one.
 */
suspend fun TaApi.moveInCustomPlaylist(
    playlistId: String,
    videoId: String,
    after: String?,
): TaPlaylist {
    val playlist = getPlaylist(playlistId)
    val ids = playlist.entries.map { it.youtubeId }
    val from = ids.indexOf(videoId)
    if (from < 0 || videoId == after) return playlist
    val others = ids - videoId
    val to = if (after == null) 0 else others.indexOf(after) + 1
    if (after != null && to == 0) return playlist
    if (from == to) return playlist
    val wanted = others.take(to) + videoId + others.drop(to)

    if (abs(from - to) < minOf(to + 1, ids.size - to)) {
        stepTo(playlistId, videoId, from, to, wanted)?.let {
            return it
        }
    }
    return if (to + 1 <= ids.size - to) {
        // The video, then everything before it, each to the top
        moveEach(playlistId, wanted.take(to + 1).asReversed(), TaPlaylistMove.TOP, playlist)
    } else {
        // The video, then everything after it, each to the bottom
        moveEach(playlistId, wanted.drop(to), TaPlaylistMove.BOTTOM, playlist)
    }
}

/** Moves the video by one place at a time, or answers null when a step didn't go by one. */
private suspend fun TaApi.stepTo(
    playlistId: String,
    videoId: String,
    from: Int,
    to: Int,
    wanted: List<String>,
): TaPlaylist? {
    val down = to > from
    var at = from
    while (at != to) {
        val moved =
            moveCustomPlaylistVideo(
                playlistId,
                videoId,
                if (down) TaPlaylistMove.DOWN else TaPlaylistMove.UP,
            )
        at += if (down) 1 else -1
        val ids = moved.entries.map { it.youtubeId }
        if (ids.indexOf(videoId) != at) return null
        if (at == to) return moved.takeIf { ids == wanted }
    }
    return null
}

private suspend fun TaApi.moveEach(
    playlistId: String,
    videoIds: List<String>,
    move: TaPlaylistMove,
    playlist: TaPlaylist,
): TaPlaylist = videoIds.fold(playlist) { _, id -> moveCustomPlaylistVideo(playlistId, id, move) }

/** Makes a playlist of TubeArchivist's own called [name], with [videoIds] in it in that order. */
suspend fun TaApi.createCustomPlaylistWith(name: String, videoIds: List<String>): TaPlaylist =
    videoIds.fold(createCustomPlaylist(name)) { made, id -> addToCustomPlaylist(made.id, id) }

/**
 * Gives one of TubeArchivist's own playlists another name. TubeArchivist can't rename one, so a new
 * playlist takes its videos over and the old one is deleted once every video is in the new one. If
 * anything goes wrong before that, the new one is deleted and the old one stays as it was.
 *
 * The playlist has a new ID afterwards.
 */
suspend fun TaApi.renameCustomPlaylist(playlistId: String, name: String): TaPlaylist {
    val old = getPlaylist(playlistId)
    // One that was deleted from the server can't be put in a playlist
    val ids = old.entries.filter { it.downloaded }.map { it.youtubeId }
    val made = createCustomPlaylist(name)
    val filled =
        try {
            ids.fold(made) { _, id -> addToCustomPlaylist(made.id, id) }
                .also { new ->
                    if (new.entries.map { it.youtubeId } != ids) {
                        throw IOException("Not every video could be moved to the renamed playlist")
                    }
                }
        } catch (e: Throwable) {
            // Also when it was cancelled halfway
            withContext(NonCancellable) { runCatching { deletePlaylist(made.id) } }
            throw e
        }
    deletePlaylist(playlistId)
    return filled
}
