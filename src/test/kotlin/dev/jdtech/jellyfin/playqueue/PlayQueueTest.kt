package dev.jdtech.jellyfin.playqueue

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayQueueTest {
    private fun video(id: String) = PlayQueueEntry(videoId = id, title = "Video $id")

    private fun queue(vararg ids: String) = PlayQueue(ids.map(::video))

    private val PlayQueue.ids
        get() = entries.map { it.videoId }

    @Test
    fun playNextGoesFirstAndAddLastGoesLast() {
        val queue = queue("a").playNext(listOf(video("b"), video("c"))).addLast(listOf(video("d")))

        assertEquals(listOf("b", "c", "a", "d"), queue.ids)
    }

    @Test
    fun addingAVideoAgainMovesIt() {
        assertEquals(listOf("c", "a", "b"), queue("a", "b", "c").playNext(listOf(video("c"))).ids)
        assertEquals(listOf("b", "c", "a"), queue("a", "b", "c").addLast(listOf(video("a"))).ids)
        assertEquals(listOf("a"), queue().addLast(listOf(video("a"), video("a"))).ids)
    }

    @Test
    fun reorderingKeepsWhatItWasNotToldOf() {
        val reordered = queue("a", "b", "c").reordered(listOf("ta:c", "ta:a", "ta:gone"))

        assertEquals(listOf("c", "a", "b"), reordered.ids)
    }

    @Test
    fun aJellyfinItemIsToldApartFromAVideo() {
        val item = PlayQueueEntry(itemId = "1234", kind = "Movie", title = "A movie")
        val queue = queue("a").addLast(listOf(item))

        assertEquals("jellyfin:1234", item.key)
        assertEquals(listOf("a"), queue.remove(item.key).ids)
        assertTrue("ta:a" in queue)
    }

    @Test
    fun itComesBackAsItWasSaved() {
        val queue = queue("a", "b").addLast(listOf(PlayQueueEntry(itemId = "1", kind = "Episode")))

        assertEquals(queue, PlayQueue.decode(queue.encode()))
        assertEquals(PlayQueue(), PlayQueue.decode(null))
        assertEquals(PlayQueue(), PlayQueue.decode("not a queue"))
    }

    @Test
    fun aPlaylistGoesOnFromWhereItIs() {
        val order = PlayOrder(listOf("a", "b", "c", "d")).at { it == "c" }!!

        assertEquals("c", order.current)
        assertEquals(listOf("d"), order.following)
        assertEquals(listOf("b", "a"), order.preceding)
        assertEquals(listOf("a", "b", "c", "d"), order.atStart().following)
        assertNull(order.at { it == "z" })
    }

    @Test
    fun shufflingKeepsTheOnePlaying() {
        val order = PlayOrder(listOf("a", "b", "c", "d")).at { it == "c" }!!
        val shuffled = order.shuffled(Random(1))

        assertTrue(shuffled.isShuffled)
        assertEquals("c", shuffled.current)
        assertEquals(setOf("a", "b", "d"), shuffled.following.toSet())
        assertEquals(emptyList(), shuffled.preceding)

        val back = shuffled.at { it == "a" }!!.unshuffled()
        assertEquals("a", back.current)
        assertEquals(listOf("b", "c", "d"), back.following)
    }

    @Test
    fun aPlaylistCanStartShuffled() {
        val shuffled = PlayOrder(listOf("a", "b", "c")).shuffled(Random(1))

        assertNull(shuffled.current)
        assertEquals(setOf("a", "b", "c"), shuffled.following.toSet())
    }
}
