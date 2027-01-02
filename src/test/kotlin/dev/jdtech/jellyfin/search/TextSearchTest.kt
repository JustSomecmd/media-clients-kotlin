package dev.jdtech.jellyfin.search

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextSearchTest {
    private val line =
        "Well, the lighthouse keeper never comes down. He’s been up there, at the Café."

    private fun marked(typed: String, text: String = line): List<String>? =
        TextQuery(typed).find(text)?.marks?.map { text.substring(it) }

    @Test
    fun everyWordInAnyOrder() {
        assertEquals(listOf("lighthouse", "keeper"), marked("lighthouse keeper"))
        assertEquals(listOf("lighthouse", "never"), marked("never lighthouse"))
        assertEquals(2, TextQuery("never lighthouse").find(line)?.terms)
    }

    @Test
    fun capitalsAndAccentsDontMatter() {
        assertEquals(listOf("Café"), marked("CAFE "))
        assertEquals(listOf("Café"), marked("café "))
        assertEquals(listOf("cafe\u0301"), marked("café ", "the cafe\u0301 there"))
    }

    @Test
    fun theLastWordMayBeUnfinished() {
        assertEquals(listOf("lighthouse"), marked("lighth"))
        assertNull(marked("lighth "))
        // Only the last one
        assertEquals(1, TextQuery("lighth keeper").find(line)?.terms)
    }

    @Test
    fun quotationMarksKeepTheOrder() {
        assertEquals(listOf("keeper never"), marked("\"keeper never\""))
        assertNull(marked("\"never keeper\""))
        // While the second one isn't typed yet
        assertEquals(listOf("keeper never"), marked("\"keeper never"))
        assertEquals(listOf("He’s been"), marked("\"he's been\""))
    }

    @Test
    fun nothingTypedIsACommand() {
        assertTrue(TextQuery("-*( …").isEmpty)
        assertTrue(TextQuery("").isEmpty)
        assertNull(TextQuery("").find(line))
        assertEquals(listOf("never"), marked("-never*"))
    }

    @Test
    fun theMostOfThemWhenNoneHasAll() {
        val texts = listOf("the lighthouse", line, "a keeper of bees")
        val all = TextQuery("lighthouse keeper").search(texts.asSequence()) { it }
        assertEquals(listOf(line), all.items.map { it.first })
        assertFalse(all.near)

        val near = TextQuery("lighthouse keeper always").search(texts.asSequence()) { it }
        assertEquals(listOf(line), near.items.map { it.first })
        assertTrue(near.near)

        val none = TextQuery("submarine ").search(texts.asSequence()) { it }
        assertTrue(none.items.isEmpty())
        assertFalse(none.near)
    }

    @Test
    fun aLongTextIsCutAroundIt() {
        val long = "word ".repeat(100) + "the lighthouse 🎲 keeper " + "word ".repeat(100)
        val piece = assertNotNull(TextQuery("lighthouse").find(long)).piece()
        assertTrue(piece.text.startsWith("… ") && piece.text.endsWith(" …"))
        assertTrue(piece.text.length in 180..230, piece.text.length.toString())
        assertEquals(listOf("lighthouse"), piece.ranges.map { piece.text.substring(it) })

        val short = assertNotNull(TextQuery("keeper").find(line)).piece()
        assertEquals(line, short.text)
        assertEquals(listOf("keeper"), short.ranges.map { short.text.substring(it) })
    }

    @Test
    fun marksThatDontFitAreLeftOut() {
        val piece =
            object : TextPiece {
                override val text = "short"
                override val marks =
                    listOf(listOf(0, 5), listOf(3, 9), listOf(4, 2), listOf(-1, 2), listOf(1))
            }
        assertEquals(listOf(0 until 5), piece.ranges)
    }
}
