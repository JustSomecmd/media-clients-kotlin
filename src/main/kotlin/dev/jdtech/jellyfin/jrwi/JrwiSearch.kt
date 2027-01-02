package dev.jdtech.jellyfin.jrwi

import dev.jdtech.jellyfin.search.TextPiece
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Contract v0.44: searching what's said in the transcripts and written in the comments

/** What [JrwiApi.searchLines] and [JrwiApi.searchComments] look through. */
enum class JrwiSearchIn(val value: String) {
    TRANSCRIPTS("transcripts"),
    COMMENTS("comments"),
}

/** What comes first. */
enum class JrwiSearchOrder(val value: String) {
    BEST("best"),
    NEWEST("newest"),
    OLDEST("oldest"),
}

/** How many there are of each, whichever was asked for: episodes, and comments. */
@Serializable data class JrwiFoundTotal(val transcripts: Int = 0, val comments: Int = 0)

/**
 * A page of what was found. With [near] nothing has every word typed, and these have the most of
 * them.
 */
@Serializable
data class JrwiFoundPage<T>(
    val items: List<T> = emptyList(),
    val total: JrwiFoundTotal = JrwiFoundTotal(),
    val near: Boolean = false,
    val page: Int = 1,
    @SerialName("page_size") val pageSize: Int = 20,
)

/** An episode with lines that match: [count] of them, of which [hits] are the best three. */
@Serializable
data class JrwiFoundEpisode(
    val item: JrwiItem,
    val count: Int = 0,
    val hits: List<JrwiFoundLine> = emptyList(),
)

/** A line of a transcript that matches. */
@Serializable
data class JrwiFoundLine(
    /** Its place in [JrwiTranscript.lines], which is the same in every version's timeline. */
    val line: Int,
    /** The part of it the first match is in, by its place in the line's parts; null without any. */
    val part: Int? = null,
    /** In the timeline of the item's main post, in seconds; null when the line isn't timed. */
    val start: Double? = null,
    val speaker: String? = null,
    val near: Boolean = false,
    override val text: String = "",
    override val marks: List<List<Int>> = emptyList(),
) : TextPiece

/** A comment that matches, without its replies. */
@Serializable
data class JrwiFoundComment(
    val comment: JrwiComment,
    /** The post it's on. */
    val post: JrwiItem,
    /** The comment it answers; null for one that answers nothing. */
    @SerialName("reply_to") val replyTo: JrwiAnswered? = null,
    /** The top comment of its thread, or itself. */
    val thread: String? = null,
    val near: Boolean = false,
    override val text: String = "",
    override val marks: List<List<Int>> = emptyList(),
) : TextPiece

/** The comment another one answers, with its first words. */
@Serializable
data class JrwiAnswered(
    val id: String,
    val author: JrwiAuthor = JrwiAuthor(),
    val text: String = "",
)
