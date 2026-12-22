package dev.jdtech.jellyfin.coordinator

import dev.jdtech.jellyfin.tubearchivist.TaPlaylistSession
import dev.jdtech.jellyfin.tubearchivist.TaVideo
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

// Contract v0.8: phase 5, what the apps kept per device that belongs to the account.

/**
 * The account's shared settings. [settings] holds each key's value; [updated] each key's time of
 * change, keys taken away included (they're in [updated] but not in [settings]). After a change,
 * [applied] and [kept] say which of the keys sent took and which were older than what's held.
 */
@Serializable
data class CoordinatorSettings(
    val settings: JsonObject = JsonObject(emptyMap()),
    val updated: Map<String, String> = emptyMap(),
    val applied: List<String> = emptyList(),
    val kept: List<String> = emptyList(),
)

/** What a `settings_changed` event says: the keys a change applied, with their new values. */
@Serializable
data class CoordinatorSettingsChange(
    val keys: List<String> = emptyList(),
    /** Each applied key's new value, JSON null for one taken away */
    val settings: JsonObject = JsonObject(emptyMap()),
    /** The device whose token sent the change */
    val device: String? = null,
)

/** The playlists being watched, newest first; [kept] after a `PUT` whose note was older. */
@Serializable
data class CoordinatorPlaylistSessions(
    val sessions: List<TaPlaylistSession> = emptyList(),
    val kept: Boolean = false,
)

/**
 * A playlist being watched with what to carry on with, as `video=1` gives it (v0.18). When
 * [resolved] is false the coordinator left the session as it was (finished, or TubeArchivist
 * couldn't be asked just then), so an app looks itself. Resolved with a null [playlist], the
 * playlist is gone from TubeArchivist; with a null [video] but a [playlist], nothing is left to
 * watch in it.
 */
data class CoordinatorSessionVideo(
    val session: TaPlaylistSession,
    val resolved: Boolean,
    /** TubeArchivist's video to carry on with, with the coordinator's place laid over it */
    val video: TaVideo? = null,
    /** Its place among the playlist's downloaded entries, from 1 */
    val number: Int? = null,
    /** How many downloaded entries the playlist has */
    val count: Int? = null,
    val playlist: CoordinatorSessionPlaylist? = null,
) {
    /** The playlist is gone from TubeArchivist. */
    val gone: Boolean
        get() = resolved && playlist == null
}

/** A session's playlist as TubeArchivist names it. */
@Serializable
data class CoordinatorSessionPlaylist(
    val name: String? = null,
    @SerialName("channel_name") val channelName: String? = null,
)

/** What a `playlist_session_changed` event says. */
@Serializable
data class CoordinatorPlaylistSessionChange(
    val session: TaPlaylistSession,
    /** The device that sent the note, or `Jellyfin` for one read from Jellyfin's copy */
    val device: String? = null,
)

@Serializable data class CoordinatorServer(val url: String? = null)

/** Where the apps reach each server, null for one the coordinator has no address for. */
@Serializable
data class CoordinatorServers(
    val tubearchivist: CoordinatorServer? = null,
    val archiver: CoordinatorServer? = null,
    val jellyfin: CoordinatorServer? = null,
)

/**
 * The shared settings' keys and values (contract v0.8), the same in both apps. The coordinator
 * keeps any value under any key without checking it, so these are the apps' agreement.
 */
object SharedSettings {
    /** `"default"` or `"#RRGGBB"` */
    const val ACCENT_COLOR = "accent_color"
    /** Milliseconds, as numbers */
    const val SEEK_BACK_MS = "seek_back_ms"
    const val SEEK_FORWARD_MS = "seek_forward_ms"
    /** Booleans. [AUTOPLAY] is for TubeArchivist's videos and Jellyfin's own */
    const val AUTOPLAY = "autoplay"
    /** Autoplay for JRWI episodes, kept apart; without it, [AUTOPLAY] stands for both */
    const val AUTOPLAY_JRWI = "autoplay_jrwi"
    const val ACCENT_CONTROLS = "accent_controls"
    const val CHAPTER_MARKERS = "chapter_markers"
    const val OFFER_DELETE_DOWNLOADS = "offer_delete_downloads"
    /** Three-letter language codes as Jellyfin gives them, or null for none picked */
    const val AUDIO_LANGUAGE = "audio_language"
    const val SUBTITLE_LANGUAGE = "subtitle_language"
    /** [SKIP_BUTTON], [SKIP_AUTO] or [SKIP_OFF] */
    const val SPONSORBLOCK = "sponsorblock"
    /** Jellyfin's intros and credits: [SKIP_BUTTON], [SKIP_AUTO] or [SKIP_OFF] */
    const val JELLYFIN_SEGMENTS = "jellyfin_segments"
    /** Followed by the archiver's show ID; the value is a [JrwiShowColor] as JSON */
    const val JRWI_SHOW_COLOR_PREFIX = "jrwi_show_color."

    const val SKIP_BUTTON = "button"
    const val SKIP_AUTO = "auto"
    const val SKIP_OFF = "off"

    /** Every key apart from the shows' colours. */
    val KEYS =
        listOf(
            ACCENT_COLOR,
            SEEK_BACK_MS,
            SEEK_FORWARD_MS,
            AUTOPLAY,
            AUTOPLAY_JRWI,
            ACCENT_CONTROLS,
            CHAPTER_MARKERS,
            OFFER_DELETE_DOWNLOADS,
            AUDIO_LANGUAGE,
            SUBTITLE_LANGUAGE,
            SPONSORBLOCK,
            JELLYFIN_SEGMENTS,
        )

    fun jrwiShowColorKey(showId: String): String = JRWI_SHOW_COLOR_PREFIX + showId

    /** The show ID of a show colour's key, or null for another key. */
    fun jrwiShowId(key: String): String? =
        key.removePrefix(JRWI_SHOW_COLOR_PREFIX).takeIf {
            key.startsWith(JRWI_SHOW_COLOR_PREFIX) && it.isNotEmpty()
        }

    fun string(value: JsonElement?): String? =
        (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    fun boolean(value: JsonElement?): Boolean? = (value as? JsonPrimitive)?.booleanOrNull

    fun long(value: JsonElement?): Long? =
        (value as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull

    fun showColor(value: JsonElement?): JrwiShowColor? {
        val obj = value as? JsonObject ?: return null
        fun color(name: String) =
            obj[name]?.takeIf { it !is JsonNull }?.jsonPrimitive?.contentOrNull
        return JrwiShowColor(color("main"), color("accent"))
    }

    fun value(color: JrwiShowColor): JsonElement =
        if (color.main == null && color.accent == null) JsonNull
        else
            buildJsonObject {
                put("main", color.main?.let(::JsonPrimitive) ?: JsonNull)
                put("accent", color.accent?.let(::JsonPrimitive) ?: JsonNull)
            }
}

/** A show's picked colours as `#RRGGBB`, null for one left to its picture. */
data class JrwiShowColor(val main: String? = null, val accent: String? = null)
