package app.lumiere.android.api

import java.util.Locale
import org.json.JSONObject

/** One line of lyrics; [start] in seconds when they are synced. */
data class LyricLine(val text: String, val start: Double?)

suspend fun Server.albums(userId: String, libraryId: String, start: Int, limit: Int, sortBy: String = "SortName",
                          descending: Boolean = false, artistId: String? = null, genre: String? = null) = items("Items", mapOf(
    "userId" to userId, "ParentId" to if (artistId == null) libraryId else null, "Recursive" to "true",
    "IncludeItemTypes" to "MusicAlbum", "SortBy" to sortBy, "ArtistIds" to artistId, "Genres" to genre,
    "SortOrder" to if (descending) "Descending" else "Ascending", "StartIndex" to "$start", "Limit" to "$limit",
))

suspend fun Server.artists(userId: String, libraryId: String, start: Int, limit: Int) = items("Artists/AlbumArtists", mapOf(
    "userId" to userId, "ParentId" to libraryId, "StartIndex" to "$start", "Limit" to "$limit", "SortBy" to "SortName",
))

/** The ten artists most played, then most held. One with no photo carries their newest album's id in [Item.albumId]. */
suspend fun Server.topArtists(libraryId: String): List<Item> =
    ifThere { items("Lumiere/Music/TopArtists", mapOf("ParentId" to libraryId, "Limit" to "10")) }.orEmpty()

/** A music library's genres; each carries one of its albums in [Item.albumId], for its card. */
suspend fun Server.musicGenres(userId: String, libraryId: String) =
    items("MusicGenres", mapOf("userId" to userId, "ParentId" to libraryId, "Limit" to "500"))

/** Tracks in a library, an album or by an artist, in the order asked for. */
suspend fun Server.tracks(userId: String, parentId: String?, start: Int, limit: Int, sortBy: List<String>,
                          descending: Boolean = false, artistId: String? = null) = items("Items", mapOf(
    "userId" to userId, "ParentId" to parentId, "Recursive" to "true", "IncludeItemTypes" to "Audio",
    "SortBy" to sortBy.joinToString(","), "SortOrder" to if (descending) "Descending" else "Ascending",
    "StartIndex" to "$start", "Limit" to "$limit", "ArtistIds" to artistId,
))

fun Server.audioUrl(itemId: String): String =
    url("Audio/$itemId/universal", mapOf("static" to "true", "MediaSourceId" to itemId)).toString()

/** A track's lyrics, or null when it has none. */
suspend fun Server.lyrics(itemId: String): List<LyricLine>? = ifThere { parseLyrics(get("Audio/$itemId/Lyrics")) }

/** Saved beside the track, as the Mac app's Edit Track does. */
suspend fun Server.saveLyrics(itemId: String, text: String) { postText("Audio/$itemId/Lyrics", text) }

/** Jellyfin's lyrics shape: timed lines, or one string of plain text. */
fun parseLyrics(body: String): List<LyricLine>? {
    val o = JSONObject(body)
    val plain = o.opt("Lyrics")
    if (plain is String) return plain.lines().map { LyricLine(it, null) }.ifEmpty { null }
    val array = o.optJSONArray("Lyrics") ?: return null
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }.map {
        LyricLine(it.optString("Text"), if (it.has("Start")) it.optLong("Start") / TICKS_PER_SECOND.toDouble() else null)
    }.ifEmpty { null }
}

/** The line being sung at [position]: the last that has started. */
fun currentLyric(lines: List<LyricLine>, position: Double): Int? {
    var found: Int? = null
    for ((i, line) in lines.withIndex()) {
        val start = line.start ?: return null
        if (start > position) break
        found = i
    }
    return found
}

/** Back to LRC, so editing synced lyrics keeps their timing. */
fun toLrc(lines: List<LyricLine>): String = lines.joinToString("\n") { line ->
    val start = line.start ?: return@joinToString line.text
    val minutes = (start / 60).toInt()
    "[%02d:%05.2f]%s".format(Locale.ROOT, minutes, start - minutes * 60, line.text)
}
