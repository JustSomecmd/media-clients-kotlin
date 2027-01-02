package dev.jdtech.jellyfin.search

import java.text.Normalizer

/** A piece of a longer text, with where in it is what was searched for. */
interface TextPiece {
    val text: String

    /** From and to, as the indices of [text]. */
    val marks: List<List<Int>>

    /** The [marks] that are in [text], for whoever draws them. */
    val ranges: List<IntRange>
        get() =
            marks.mapNotNull { mark ->
                val from = mark.getOrNull(0) ?: return@mapNotNull null
                val to = mark.getOrNull(1) ?: return@mapNotNull null
                if (from in 0 until to && to <= text.length) from until to else null
            }
}

/**
 * What was typed to find in longer texts, such as a transcript's lines and comments. The rules are
 * the JRWI archiver's (contract v0.44, "Search"), so an app that searches by itself, offline, finds
 * the same:
 *
 * Every word typed has to be in the text, in any order, whatever the capitals and accents. The last
 * word may be unfinished, unless a space follows it. Words in quotation marks are found only next
 * to each other in that order. No typos are forgiven. When no text has every word, those with the
 * most of them are found.
 */
class TextQuery(typed: String) {
    private class Term(val words: List<String>, val unfinished: Boolean)

    private val terms: List<Term> = buildList {
        PARTS.findAll(typed).forEach { part ->
            val quoted = part.groups[1]
            if (quoted != null) {
                val words = wordsOf(quoted.value).map { it.folded }
                if (words.isNotEmpty()) add(Term(words, unfinished = false))
            } else {
                wordsOf(part.value).forEach { add(Term(listOf(it.folded), unfinished = false)) }
            }
        }
        val last = typed.lastOrNull()
        if (isNotEmpty() && last != null && !last.isWhitespace() && last != '"') {
            val end = removeAt(size - 1)
            add(Term(end.words, unfinished = end.words.size == 1))
        }
    }

    /** Nothing to search for: no letters or figures. */
    val isEmpty: Boolean
        get() = terms.isEmpty()

    /** What of it is in [text]; null when none of it is. */
    fun find(text: String): TextFound? {
        if (terms.isEmpty()) return null
        val words = wordsOf(text)
        val marks = mutableListOf<IntRange>()
        var found = 0
        for (term in terms) {
            var here = false
            for (at in 0..words.size - term.words.size) {
                if (!term.isAt(words, at)) continue
                here = true
                marks += words[at].from until words[at + term.words.size - 1].to
            }
            if (here) found++
        }
        if (found == 0) return null
        return TextFound(text, found, joined(marks))
    }

    /**
     * Those of [items] whose text has every word, in their own order; or when none has, those with
     * the most of them.
     */
    fun <T> search(items: Sequence<T>, text: (T) -> String): TextResults<T> {
        val found = items.mapNotNull { item -> find(text(item))?.let { item to it } }.toList()
        val most = found.maxOfOrNull { it.second.terms } ?: 0
        return TextResults(
            found.filter { it.second.terms == most },
            near = most in 1 until terms.size,
        )
    }

    private fun Term.isAt(text: List<Word>, at: Int): Boolean =
        words.indices.all { index ->
            val word = text[at + index].folded
            if (unfinished) word.startsWith(words[index]) else word == words[index]
        }

    private fun joined(marks: List<IntRange>): List<IntRange> = buildList {
        for (mark in marks.sortedWith(compareBy({ it.first }, { it.last }))) {
            val before = lastOrNull()
            if (before != null && mark.first <= before.last + 1) {
                set(size - 1, before.first..maxOf(before.last, mark.last))
            } else {
                add(mark)
            }
        }
    }

    private companion object {
        // What's in quotation marks, also while the second one isn't typed yet, or a run of others
        val PARTS = Regex("\"([^\"]*)\"?|[^\\s\"]+")
    }
}

/** What [TextQuery.search] found. With [near] nothing has every word, and these have the most. */
class TextResults<T>(val items: List<Pair<T, TextFound>>, val near: Boolean)

/** Where in [text] what was typed is: [terms] of its words, at [marks]. */
class TextFound(private val text: String, val terms: Int, val marks: List<IntRange>) {
    /**
     * The text around the first of them, up to about [length] characters, with "…" where it's
     * cut.
     */
    fun piece(length: Int = PIECE): Piece {
        var from = 0
        var to = text.length
        val first = marks.first()
        if (text.length > length) {
            from = (first.first - length / 3).coerceAtLeast(0)
            if (from > 0) {
                val space = text.indexOf(' ', from)
                if (space in 0 until first.first) from = space + 1
            }
            to = (from + length).coerceAtMost(text.length)
            if (to < text.length) {
                val space = text.lastIndexOf(' ', to)
                if (space > first.last) to = space
            }
        }
        // Never through the middle of an emoji
        if (from > 0 && text[from].isLowSurrogate()) from--
        if (to < text.length && text[to].isLowSurrogate()) to++
        val head = if (from > 0) "… " else ""
        val tail = if (to < text.length) " …" else ""
        val shift = head.length - from
        return Piece(
            text = head + text.substring(from, to) + tail,
            marks =
                marks
                    .filter { it.last >= from && it.first < to }
                    .map {
                        listOf(maxOf(it.first, from) + shift, minOf(it.last + 1, to) + shift)
                    },
        )
    }

    data class Piece(override val text: String, override val marks: List<List<Int>>) : TextPiece

    private companion object {
        const val PIECE = 220
    }
}

/** A word of a text, as it's compared, and where it is: [from] up to [to]. */
private class Word(val folded: String, val from: Int, val to: Int)

/**
 * The words of [text]: runs of letters and figures, in small letters without accents. An emoji is
 * none.
 */
private fun wordsOf(text: String): List<Word> = buildList {
    val word = StringBuilder()
    var from = -1
    for (index in 0..text.length) {
        val c = text.getOrNull(index)
        val accent = c != null && from >= 0 && c.category == CharCategory.NON_SPACING_MARK
        if (c != null && (accent || c.isLetterOrDigit())) {
            if (from < 0) from = index
            word.appendFolded(c)
        } else if (from >= 0) {
            if (word.isNotEmpty()) add(Word(word.toString(), from, index))
            word.clear()
            from = -1
        }
    }
}

private fun StringBuilder.appendFolded(c: Char) {
    if (c < '\u0080') {
        append(c.lowercaseChar())
        return
    }
    for (part in Normalizer.normalize(c.lowercase(), Normalizer.Form.NFKD)) {
        if (part.category != CharCategory.NON_SPACING_MARK) append(part)
    }
}
