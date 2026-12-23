package dev.jdtech.jellyfin.playqueue

import kotlin.random.Random
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A video waiting to be played: one of TubeArchivist's by [videoId], or an episode or movie of
 * Jellyfin's by [itemId]. The rest is what a list shows of it without asking a server.
 */
@Serializable
data class PlayQueueEntry(
    val videoId: String? = null,
    val itemId: String? = null,
    /** What [itemId] is, as Jellyfin names it: Episode or Movie. */
    val kind: String? = null,
    val title: String = "",
    /** The channel or show. */
    val subtitle: String? = null,
    val thumbUrl: String? = null,
    /** How long it is, in seconds. */
    val duration: Double? = null,
) {
    /** The same for the same video, however it was added. */
    val key: String
        get() = videoId?.let { "ta:$it" } ?: "jellyfin:$itemId"
}

/**
 * The videos waiting to be played, first one first. It's a list of this device's own, apart from
 * any playlist: a video leaves it as it starts, and once it's empty playback goes on with what it
 * came from. A video is in it once, so adding it again moves it.
 */
@Serializable
data class PlayQueue(val entries: List<PlayQueueEntry> = emptyList()) {
    val isEmpty: Boolean
        get() = entries.isEmpty()

    operator fun contains(key: String): Boolean = entries.any { it.key == key }

    /** With [added] before everything else, in the order given. */
    fun playNext(added: List<PlayQueueEntry>): PlayQueue {
        val new = added.distinctBy { it.key }
        return PlayQueue(new + without(new))
    }

    /** With [added] after everything else, in the order given. */
    fun addLast(added: List<PlayQueueEntry>): PlayQueue {
        val new = added.distinctBy { it.key }
        return PlayQueue(without(new) + new)
    }

    fun remove(key: String): PlayQueue = PlayQueue(entries.filter { it.key != key })

    /**
     * In the order of [keys]. An entry that [keys] leaves out, such as one added meanwhile, keeps
     * to the end.
     */
    fun reordered(keys: List<String>): PlayQueue {
        val byKey = entries.associateBy { it.key }
        val first = keys.distinct().mapNotNull(byKey::get)
        return PlayQueue(first + without(first))
    }

    fun shuffled(random: Random = Random): PlayQueue = PlayQueue(entries.shuffled(random))

    fun encode(): String = json.encodeToString(serializer(), this)

    private fun without(others: List<PlayQueueEntry>): List<PlayQueueEntry> {
        val keys = others.mapTo(HashSet()) { it.key }
        return entries.filter { it.key !in keys }
    }

    companion object {
        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
        }

        /** What [encode] saved, or an empty queue when it can't be read. */
        fun decode(saved: String?): PlayQueue =
            try {
                saved?.let { json.decodeFromString(serializer(), it) } ?: PlayQueue()
            } catch (_: IllegalArgumentException) {
                PlayQueue()
            }
    }
}
