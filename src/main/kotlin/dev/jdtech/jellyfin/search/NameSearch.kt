package dev.jdtech.jellyfin.search

import java.text.Normalizer

/**
 * How well a name fits what was typed: the fewer of each the better, in this order. A name with
 * [typos] was only found by forgiving them.
 */
data class SearchMatch(
    val typos: Int,
    /** How many of the words typed are only the beginning of one. */
    val beginnings: Int,
    /** The words aren't next to each other as they were typed. */
    val apart: Boolean,
) : Comparable<SearchMatch> {
    val near: Boolean
        get() = typos > 0

    override fun compareTo(other: SearchMatch): Int =
        compareValuesBy(this, other, { it.typos }, { it.beginnings }, { it.apart })
}

/**
 * What was typed in a search, to look for in names and titles, forgiving typos. The rules are the
 * media coordinator's (contract v0.23, "Search"), so an app that searches by itself, offline or
 * without a coordinator, finds the same:
 *
 * Every word typed has to be a word of the name, the beginning of one, or nearly one, in any order.
 * A letter wrong, missing or too many, or two neighbours swapped, is one typo: none are forgiven in
 * a word of up to 3 letters, one up to 7, two from 8. A word with a figure is never matched nearly.
 * Two neighbouring words count as one word too, typed or in the name, and so do all of either.
 */
class SearchQuery(text: String) {
    private val words =
        searchText(text.take(QUERY_MAX)).split(' ').filter { it.isNotEmpty() }.take(WORDS_MAX)

    private val spans: List<Span> = buildList {
        words.forEachIndexed { index, word -> add(Span(index, index + 1, word, words.size)) }
        for (index in 0 until words.size - 1) {
            add(Span(index, index + 2, words[index] + words[index + 1], words.size))
        }
        if (words.size > 2) add(Span(0, words.size, words.joinToString(""), words.size))
    }

    /** Nothing to search for: no letters or figures. */
    val isEmpty: Boolean
        get() = words.isEmpty()

    /** How a channel's or playlist's [name] fits, or null when it doesn't. */
    fun name(name: String): SearchMatch? = match(Words(name, whole = true), null)

    /**
     * How a video fits, whose words may be in its [title] and its [channel]'s name, with at least
     * one of them in the title; null when it doesn't.
     */
    fun title(title: String, channel: String? = null): SearchMatch? =
        match(Words(title, whole = false), channel?.let { Words(it, whole = true) })

    /** Those of [items] whose [name] fits, the best first, else in the order they were in. */
    fun <T> search(items: Iterable<T>, name: (T) -> String): List<Pair<T, SearchMatch>> =
        items
            .mapNotNull { item -> name(name(item))?.let { item to it } }
            .sortedWith(compareBy { it.second })

    private fun match(text: Words, channel: Words?): SearchMatch? {
        if (words.isEmpty()) return null
        // The cheapest way to the end from each word, with and without one in the text so far
        val inside = IntArray(words.size + 1) { FAR }
        val outside = IntArray(words.size + 1) { FAR }
        outside[0] = 0
        val ordered = spans.sortedBy { it.from }
        for (span in ordered) {
            val before = minOf(inside[span.from], outside[span.from])
            if (before == FAR) continue
            span.cost(text)?.let { inside[span.to] = minOf(inside[span.to], before + it) }
            if (channel == null) continue
            span.cost(channel)?.let {
                if (inside[span.from] < FAR) {
                    inside[span.to] = minOf(inside[span.to], inside[span.from] + it)
                }
                if (outside[span.from] < FAR) {
                    outside[span.to] = minOf(outside[span.to], outside[span.from] + it)
                }
            }
        }
        val cost = inside[words.size]
        if (cost >= FAR) return null
        return SearchMatch(cost / TYPO, cost % TYPO, words.size > 1 && apart(text))
    }

    private fun apart(text: Words): Boolean {
        val next =
            text.singles.windowed(words.size).any { row ->
                row.withIndex().all { (index, word) -> spans[index].fits(word) }
            }
        return !next && words.joinToString("") !in text.unspaced
    }

    /** One or more neighbouring words as typed, taken as one. */
    private class Span(val from: Int, val to: Int, private val typed: String, count: Int) {
        private val last = to == count
        private val glued = to - from > 1
        private val forgiven = forgivenIn(typed)
        private val withoutSpaces = typed.hasUnspaced()

        /**
         * How far the best word of [text] is from this: [TYPO] for each typo, 1 for a beginning.
         */
        fun cost(text: Words): Int? {
            var best: Int? = null
            for (word in text.singles + text.joined) {
                if (word == typed) return 0
                if (word.startsWith(typed)) best = 1
            }
            if (withoutSpaces && typed in text.unspaced) return 0
            if (best != null || forgiven == 0) return best
            text.singles.forEach { best = lower(best, near(it, beginnings = last)) }
            // Two glued together here and there would forgive more than the words by themselves
            if (!glued) text.joined.forEach { best = lower(best, near(it, beginnings = false)) }
            return best
        }

        fun fits(word: String): Boolean =
            word.startsWith(typed) || near(word, beginnings = last) != null

        private fun lower(a: Int?, b: Int?): Int? =
            if (a == null) b else if (b == null) a else minOf(a, b)

        private fun near(word: String, beginnings: Boolean): Int? {
            if (forgiven == 0 || word.length <= 2) return null
            if (word.length < typed.length - forgiven) return null
            val long = word.length > typed.length + forgiven
            if (long && !beginnings) return null
            if (word.any(Character::isDigit) || word.hasUnspaced()) return null
            val (whole, beginning) = typos(typed, word.take(typed.length + forgiven + 1))
            return when {
                beginnings && beginning <= forgiven && (long || beginning < whole) ->
                    beginning * TYPO + 1
                !long && whole <= forgiven -> whole * TYPO
                else -> null
            }
        }
    }

    /** A name by its words, and by two neighbouring ones, or for a [whole] name all, as one. */
    private class Words(name: String, whole: Boolean) {
        val singles = searchText(name).split(' ').filter { it.isNotEmpty() }
        val joined =
            singles.zipWithNext { a, b -> a + b } +
                if (whole && singles.size > 2) listOf(singles.joinToString("")) else emptyList()
        val unspaced = singles.joinToString("")
    }

    companion object {
        // What's looked at of a query
        private const val QUERY_MAX = 200
        private const val WORDS_MAX = 12

        // More than every beginning of a query together
        private const val TYPO = 1_000
        private const val FAR = TYPO * TYPO

        private const val FIRST_FORGIVEN = 4
        private const val TWO_FORGIVEN = 8

        /** How many typos are forgiven in a word as typed. */
        private fun forgivenIn(word: String): Int =
            when {
                word.length < FIRST_FORGIVEN -> 0
                word.any(Character::isDigit) || word.hasUnspaced() -> 0
                word.length < TWO_FORGIVEN -> 1
                else -> 2
            }

        /**
         * How many typos [typed] is from [word], and from the nearest beginning of it, counting a
         * letter wrong, missing or too many, or two neighbours swapped, as one.
         */
        internal fun typos(typed: String, word: String): Pair<Int, Int> {
            var beforeLast = IntArray(typed.length + 1)
            var last = IntArray(typed.length + 1) { it }
            var least = last[typed.length]
            for (at in 1..word.length) {
                val row = IntArray(typed.length + 1)
                row[0] = at
                for (n in 1..typed.length) {
                    val same = typed[n - 1] == word[at - 1]
                    var cost = minOf(last[n] + 1, row[n - 1] + 1, last[n - 1] + if (same) 0 else 1)
                    if (
                        n > 1 &&
                            at > 1 &&
                            typed[n - 1] == word[at - 2] &&
                            typed[n - 2] == word[at - 1]
                    ) {
                        cost = minOf(cost, beforeLast[n - 2] + 1)
                    }
                    row[n] = cost
                }
                least = minOf(least, row[typed.length])
                beforeLast = last
                last = row
            }
            return last[typed.length] to least
        }
    }
}

/**
 * A name or a query as they're compared: small letters without accents, apostrophes dropped and
 * other punctuation as single spaces.
 */
fun searchText(text: String): String {
    val bare = text.filterNot { it in APOSTROPHES }.lowercase()
    val plain = Normalizer.normalize(bare, Normalizer.Form.NFKD).lowercase()
    val letters = buildString {
        for (c in plain) {
            // Accents of the Latin, Greek and Cyrillic scripts; others belong to their letter
            if (c in '\u0300'..'\u036f') continue
            append(LETTERS[c] ?: c)
        }
    }
    val whole = Normalizer.normalize(letters, Normalizer.Form.NFC)
    return buildString {
            whole.codePoints().forEach { c -> if (isKept(c)) appendCodePoint(c) else append(' ') }
        }
        .split(' ')
        .filter { it.isNotEmpty() }
        .joinToString(" ")
}

private fun isKept(codePoint: Int): Boolean =
    Character.isLetterOrDigit(codePoint) || Character.getType(codePoint).toByte() in KEPT_TYPES

private val KEPT_TYPES =
    setOf(
        Character.NON_SPACING_MARK,
        Character.COMBINING_SPACING_MARK,
        Character.ENCLOSING_MARK,
        Character.LETTER_NUMBER,
        Character.OTHER_NUMBER,
    )

private const val APOSTROPHES = "'\u2019\u2018\u02bc`\u00b4\u02bb\u2032\uff07"

private val LETTERS =
    mapOf(
        'ø' to "o",
        'ł' to "l",
        'đ' to "d",
        'ð' to "d",
        'þ' to "th",
        'æ' to "ae",
        'œ' to "oe",
        'ı' to "i",
        'ß' to "ss",
        'ς' to "σ",
    )

/** Whether any of it is in a script written without spaces: Chinese, Japanese, Thai and such. */
private fun String.hasUnspaced(): Boolean = codePoints().anyMatch { c -> UNSPACED.any { c in it } }

private val UNSPACED =
    listOf(
        0x0e00..0x0eff, // Thai, Lao
        0x1000..0x109f, // Burmese
        0x1780..0x17ff, // Khmer
        0x3040..0x30ff, // kana
        0x31f0..0x31ff,
        0x3400..0x4dbf, // Chinese characters
        0x4e00..0x9fff,
        0xf900..0xfaff,
        0x20000..0x3ffff,
    )
