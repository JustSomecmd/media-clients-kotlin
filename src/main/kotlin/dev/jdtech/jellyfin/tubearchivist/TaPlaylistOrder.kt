package dev.jdtech.jellyfin.tubearchivist

/**
 * How a playlist's videos are listed and played: in the playlist's own order, or in one worked out
 * from the videos, which changes nothing on the server.
 */
enum class TaPlaylistOrder {
    PLAYLIST,
    PLAYLIST_REVERSED,
    NEWEST,
    OLDEST,
    MOST_VIEWED,
    LONGEST,
    SHORTEST,
    TITLE;

    /**
     * [videos], given in the playlist's order, in this one. Those that don't say what they're
     * ordered by come last, and equal ones keep the playlist's order.
     */
    fun apply(videos: List<TaVideo>): List<TaVideo> =
        when (this) {
            PLAYLIST -> videos
            PLAYLIST_REVERSED -> videos.asReversed().toList()
            NEWEST -> videos.by(descending = true) { it.published?.take(DATE_LENGTH) }
            OLDEST -> videos.by(descending = false) { it.published?.take(DATE_LENGTH) }
            MOST_VIEWED -> videos.by(descending = true) { it.stats?.viewCount }
            LONGEST -> videos.by(descending = true) { it.length }
            SHORTEST -> videos.by(descending = false) { it.length }
            TITLE -> videos.sortedBy { it.title.lowercase() }
        }

    private val TaVideo.length: Double?
        get() = player?.duration?.takeIf { it > 0 }

    private fun <C : Comparable<C>> List<TaVideo>.by(
        descending: Boolean,
        value: (TaVideo) -> C?,
    ): List<TaVideo> {
        val (known, unknown) = partition { value(it) != null }
        val sorted =
            if (descending) known.sortedByDescending { value(it) } else known.sortedBy { value(it) }
        return sorted + unknown
    }

    companion object {
        private const val DATE_LENGTH = 10

        fun fromName(name: String?): TaPlaylistOrder =
            entries.firstOrNull { it.name == name } ?: PLAYLIST
    }
}
