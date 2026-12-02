package dev.jdtech.jellyfin.jrwi

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class JrwiModelsTest {
    private val item =
        JrwiItem(
            id = 1,
            video = JrwiVideo(postId = 10, duration = 3600.0),
            audio = JrwiAudio(postId = 11, url = "/audio.m4a", duration = 3630.0),
            sync = JrwiSync(offset = 30.0, checked = true),
        )

    @Test
    fun audioAndVideoTimesFollowTheOffset() {
        assertEquals(130.0, item.audioSeconds(100.0))
        assertEquals(70.0, item.videoSeconds(100.0))
    }

    @Test
    fun audioAndVideoTimesStayInsideEachVersion() {
        assertEquals(0.0, item.videoSeconds(10.0))
        assertEquals(3630.0, item.audioSeconds(3620.0))
    }

    @Test
    fun playedFractionUsesTheSavedVersionsLength() {
        val inAudio = item.copy(progress = JrwiProgress(postId = 11, position = 363.0))
        assertEquals(0.1f, inAudio.playedFraction)
        val inVideo = item.copy(progress = JrwiProgress(postId = 10, position = 1800.0))
        assertEquals(0.5f, inVideo.playedFraction)
    }

    @Test
    fun playedFractionIsNullWhenFinishedOrUnplayed() {
        assertNull(item.playedFraction)
        assertNull(
            item
                .copy(progress = JrwiProgress(postId = 10, position = 100.0, finished = true))
                .playedFraction
        )
    }

    @Test
    fun transcriptPostIsTheVersionThatPlays() {
        assertNull(item.transcriptPost(audio = true))
        val withTranscript = item.copy(transcript = true)
        assertEquals(11L, withTranscript.transcriptPost(audio = true))
        assertEquals(10L, withTranscript.transcriptPost(audio = false))
    }

    @Test
    fun transcriptLineIsTheLastOneStarted() {
        val transcript =
            JrwiTranscript(
                aligned = true,
                lines =
                    listOf(
                        JrwiTranscriptLine(start = 0.0, text = "a"),
                        JrwiTranscriptLine(start = null, text = "untimed"),
                        JrwiTranscriptLine(start = 5.0, text = "b"),
                        JrwiTranscriptLine(start = 9.0, text = "c"),
                    ),
            )
        val times = JrwiTranscriptTimes(transcript)
        assertEquals(0, times.lineAt(4.0))
        assertEquals(2, times.lineAt(4.9))
        assertEquals(3, times.lineAt(100.0))
    }

    @Test
    fun unalignedTranscriptHasNoTimedLines() {
        val times =
            JrwiTranscriptTimes(
                JrwiTranscript(aligned = false, lines = listOf(JrwiTranscriptLine(start = 1.0)))
            )
        assertEquals(false, times.any)
        assertEquals(-1, times.lineAt(10.0))
    }
}
