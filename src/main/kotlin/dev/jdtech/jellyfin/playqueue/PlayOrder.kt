package dev.jdtech.jellyfin.playqueue

import kotlin.random.Random

/**
 * The order a playlist's videos are played in, and where it is in them. Shuffling keeps the one
 * playing and puts the rest behind it in a random order; [unshuffled] goes back to the playlist's
 * own order from the one playing.
 */
class PlayOrder<T>
private constructor(
    private val source: List<T>,
    private val order: List<Int>,
    private val position: Int,
    val isShuffled: Boolean,
) {
    constructor(items: List<T>) : this(items, items.indices.toList(), -1, false)

    /** Every item, in the order they're played in. */
    val items: List<T>
        get() = order.map(source::get)

    val current: T?
        get() = order.getOrNull(position)?.let(source::get)

    /** What comes after the current one, the next first. All of them before it has started. */
    val following: List<T>
        get() = order.drop(position + 1).map(source::get)

    /** What came before the current one, the closest first. */
    val preceding: List<T>
        get() = order.take(position.coerceAtLeast(0)).asReversed().map(source::get)

    /** At the first item [matches] is true for, or null when there's none. */
    fun at(matches: (T) -> Boolean): PlayOrder<T>? {
        val index = order.indexOfFirst { matches(source[it]) }
        return if (index < 0) null else PlayOrder(source, order, index, isShuffled)
    }

    /** Before the first item, where a playlist that starts over is. */
    fun atStart(): PlayOrder<T> = PlayOrder(source, order, -1, isShuffled)

    fun shuffled(random: Random = Random): PlayOrder<T> {
        val playing = order.getOrNull(position)
        val rest = source.indices.filter { it != playing }.shuffled(random)
        return if (playing == null) PlayOrder(source, rest, -1, true)
        else PlayOrder(source, listOf(playing) + rest, 0, true)
    }

    fun unshuffled(): PlayOrder<T> =
        PlayOrder(source, source.indices.toList(), order.getOrNull(position) ?: -1, false)
}
