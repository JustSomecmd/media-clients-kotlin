package dev.jdtech.jellyfin.tubearchivist

import java.io.IOException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Waits for videos that [TaApi.ignoreVideo] was asked for to be on the ignore list, and gives those
 * that aren't when [timeout] is up. Looks for them every [every].
 *
 * With [takeFromQueue] one that something put back in the download queue meanwhile, such as a
 * rescan, is moved to the ignore list. Leave it off when the user may have added it since.
 */
suspend fun TaApi.waitUntilIgnored(
    videoIds: Collection<String>,
    timeout: Duration = 90.seconds + 20.seconds * videoIds.size,
    every: Duration = 5.seconds,
    takeFromQueue: Boolean = true,
): Set<String> {
    val left = videoIds.toMutableSet()
    withTimeoutOrNull(timeout) {
        while (true) {
            // TubeArchivist goes through them in turn, so the first ones tell enough
            for (videoId in left.take(LOOKED_AT_ONCE)) {
                val ignored =
                    try {
                        when (getDownload(videoId)?.status) {
                            null -> false
                            "ignore" -> true
                            else -> {
                                if (takeFromQueue) setDownloadStatus(videoId, "ignore")
                                true
                            }
                        }
                    } catch (_: IOException) {
                        // Asked again at the next look
                        false
                    }
                if (ignored) left -= videoId
            }
            if (left.isEmpty()) break
            delay(every)
        }
    }
    return left
}

private const val LOOKED_AT_ONCE = 10
