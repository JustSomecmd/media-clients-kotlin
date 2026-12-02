package dev.jdtech.jellyfin.tubearchivist

import kotlin.test.Test
import kotlin.test.assertEquals

class TaPlaylistSessionSyncTest {
    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day

    private fun note(id: String, at: Long, video: String = "v", done: Boolean = false) =
        TaPlaylistSession(id, "Playlist $id", video, at, done)

    @Test
    fun newestNoteOfEachPlaylistWinsNewestFirst() {
        val phone = listOf(note("a", now - 10, video = "phone"), note("b", now - 5))
        val desktop = listOf(note("a", now - 1, video = "desktop"))

        val merged = TaPlaylistSessionSync.merge(phone, desktop, now = now)

        assertEquals(listOf("a", "b"), merged.map { it.playlistId })
        assertEquals("desktop", merged.first().videoId)
    }

    @Test
    fun finishedPlaylistsAreForgottenAfterAMonth() {
        val merged =
            TaPlaylistSessionSync.merge(
                listOf(
                    note("old", now - 31 * day, done = true),
                    note("new", now - day, done = true),
                ),
                now = now,
            )
        assertEquals(listOf("new"), merged.map { it.playlistId })
    }

    @Test
    fun keepsAtMostTwenty() {
        val many = (1..25).map { note("p$it", now - it) }
        assertEquals(
            TaPlaylistSessionSync.MAX_SESSIONS,
            TaPlaylistSessionSync.merge(many, now = now).size,
        )
    }

    @Test
    fun encodedNotesReadBackAndBadTextReadsAsNone() {
        val notes = listOf(note("a", now))
        assertEquals(notes, TaPlaylistSessionSync.decode(TaPlaylistSessionSync.encode(notes)))
        assertEquals(emptyList(), TaPlaylistSessionSync.decode("not json"))
        assertEquals(emptyList(), TaPlaylistSessionSync.decode(null))
    }
}
