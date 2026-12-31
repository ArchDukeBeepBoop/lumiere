package app.lumiere.android.api

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId

/** Ticks are Jellyfin's unit: 10,000,000 to the second. */
const val TICKS_PER_SECOND = 10_000_000L

/** One item from the server, holding only what the screens draw. */
data class Item(
    val id: String,
    val name: String,
    val type: String,
    val overview: String? = null,
    val year: Int? = null,
    val seriesId: String? = null,
    val seriesName: String? = null,
    val seasonId: String? = null,
    val seasonName: String? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val runtimeTicks: Long? = null,
    val positionTicks: Long = 0,
    val played: Boolean = false,
    /** How often it has been watched. */
    val playCount: Int = 0,
    /** When it was last played, on any device: the server's ISO date. */
    val lastPlayed: String? = null,
    val unplayedCount: Int? = null,
    val primaryTag: String? = null,
    val backdropTag: String? = null,
    val parentBackdropId: String? = null,
    val parentBackdropTag: String? = null,
    val seriesPrimaryTag: String? = null,
    val thumbTag: String? = null,
    val officialRating: String? = null,
    val communityRating: Double? = null,
    val genres: List<String> = emptyList(),
    val collectionType: String? = null,
    val isFolder: Boolean = false,
    val mediaSourceId: String? = null,
    val streams: List<MediaStream> = emptyList(),
    val chapters: List<Chapter> = emptyList(),
    /** The library it is in, as UserViews names it. See Privacy. */
    val libraryId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val albumArtist: String? = null,
    val artists: List<String> = emptyList(),
    val favorite: Boolean = false,
    val parentId: String? = null,
    val logoTag: String? = null,
    /** The show's logo, on an episode: drawn only where the show has one. */
    val seriesLogoTag: String? = null,
    val people: List<Person> = emptyList(),
    val studios: List<String> = emptyList(),
    val extraType: String? = null,
    val childCount: Int? = null,
    /** When it was added to the library: the server's ISO date, which sorts as text. */
    val dateCreated: String? = null,
    val originalTitle: String? = null,
    val tags: List<String> = emptyList(),
    /** A show's own episodes, specials left out: null from a Mac that doesn't count them. */
    val episodes: Int? = null,
    val episodesWatched: Int? = null,
    /** What the Mac found wrong with the file itself: see [incomplete]. */
    val missing: String? = null,
) {
    val isAudio get() = type == "Audio"
    val isAlbum get() = type == "MusicAlbum"
    val isEpisode get() = type == "Episode"
    val isSeries get() = type == "Series"
    val isPlayable get() = type in setOf("Movie", "Episode", "Video", "MusicVideo", "Trailer")

    /** Fraction watched, for the bar under a card; null when not started. */
    val progress: Float?
        get() {
            val total = runtimeTicks ?: return null
            if (positionTicks <= 0 || total <= 0) return null
            return (positionTicks.toFloat() / total).coerceIn(0f, 1f)
        }

    /** What it is, in a word. */
    val kind: String?
        get() = when (type) {
            "Series" -> "TV Show"
            "MusicAlbum" -> "Album"
            "Audio" -> "Song"
            "Movie", "Episode", "Video" -> type
            else -> null
        }

    /** What a title goes by: an episode by its show, anything else by its own name. */
    val heading: String get() = if (isEpisode) seriesName ?: name else name

    /** "S1 · E4 · Pilot" for an episode, nothing otherwise. */
    val episodeLine: String? get() = if (isEpisode) listOfNotNull(episodeLabel, name.ifEmpty { null }).joinToString(" · ") else null

    /** Who a song is by: everyone credited on it, else the album's artist. */
    val artistLine: String get() = artists.joinToString(", ").ifEmpty { albumArtist.orEmpty() }

    /** A song kept on this phone, not on the Mac: its id is where it is. */
    val onPhone: Boolean get() = id.startsWith("content:") || id.startsWith("file:")

    /** "1 hr 32 min", where its length is known. */
    val length: String? get() = runtimeTicks?.takeIf { it > 0 }?.let { minutesInWords((it / TICKS_PER_SECOND / 60).coerceAtLeast(1)) }

    /** "35 min left" of a title under way. */
    val timeLeft: String?
        get() = if (progress == null) null else minutesInWords((((runtimeTicks ?: 0) - positionTicks) / TICKS_PER_SECOND / 60).coerceAtLeast(1)) + " left"

    /** "S1 · E4" for an episode, nothing otherwise. */
    val episodeLabel: String?
        get() {
            if (!isEpisode) return null
            val season = parentIndexNumber?.let { "S$it" }
            val episode = indexNumber?.let { "E$it" }
            return listOfNotNull(season, episode).joinToString(" · ").ifEmpty { null }
        }
}

/** A show's own figures: specials and extras are not counted. */
data class ShowCounts(val seasons: Int, val episodes: Int, val watched: Int) {
    val left get() = (episodes - watched).coerceAtLeast(0)
    val share get() = if (episodes == 0) 0f else (watched.toFloat() / episodes).coerceIn(0f, 1f)
}

val Item.counts: ShowCounts? get() = episodes?.let { ShowCounts(childCount ?: 0, it, episodesWatched ?: 0) }

/** What is wrong with a video whose file is not all there, in the Mac's words. */
val Item.incomplete: String? get() = incompleteWords(missing)

fun incompleteWords(why: String?): String? = when (why) {
    null -> null
    "empty" -> "This file is empty. Its download never finished."
    "holes" -> "Parts of this file are missing. It may stop or skip."
    "cut" -> "This file is cut short. The end is missing."
    else -> "This file is not complete."
}

/** "4K" or "HD", else nothing. By its width first: a film with its black bars cut off has lost height, not detail. */
fun pictureSize(width: Int?, height: Int?): String? = when {
    (width ?: 0) >= 3400 || (height ?: 0) >= 2000 -> "4K"
    (width ?: 0) >= 1200 || (height ?: 0) >= 700 -> "HD"
    else -> null
}

/** 92 as "1 hr 32 min". */
fun minutesInWords(total: Long): String = when {
    total < 60 -> "$total min"
    total % 60 == 0L -> "${total / 60} hr"
    else -> "${total / 60} hr ${total % 60} min"
}

/** "42:10", or "1:42:10" from an hour. */
fun clock(seconds: Double): String {
    val s = seconds.toInt().coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** What is left, "−3:10". */
fun clockLeft(seconds: Double): String = "−" + clock(seconds)

/** Someone in the cast or crew; [role] is the character for an actor. */
data class Person(val id: String, val name: String, val role: String?, val type: String?, val imageTag: String?)

data class MediaStream(
    val index: Int,
    val type: String,
    val language: String?,
    val title: String?,
    val codec: String?,
    val isDefault: Boolean,
    val isExternal: Boolean,
    val width: Int? = null,
    val height: Int? = null,
    val bitDepth: Int? = null,
    val isHdr: Boolean = false,
) {
    /** What a subtitle file of this kind ends in. */
    val extension: String get() = when (val kind = codec?.lowercase()) { null, "subrip", "srt" -> "srt"; "ass", "ssa" -> "ass"; else -> kind }
}

/** The subtitles in files of their own beside the video. */
val Item.sidecars: List<MediaStream> get() = streams.filter { it.type == "Subtitle" && it.isExternal }

data class Chapter(val startSeconds: Double, val name: String?)

/** An intro, recap or credits mark the player can offer to skip. */
data class Segment(val type: String, val startSeconds: Double, val endSeconds: Double)

data class Session(
    val serverUrl: String,
    val userId: String,
    val userName: String,
    val token: String,
    val serverName: String,
)

/** From here on a title counts as watched, and Play begins it again. */
const val WATCHED_AT = 0.95

/** Whether a title left at [ticks] was seen to its end: there is nothing to go on with, whatever the Mac keeps as its place. */
fun isOver(ticks: Long, runtime: Long?): Boolean = runtime != null && runtime > 0 && ticks > runtime * WATCHED_AT

private val MARKED_3D = Regex("""(?i)(\b3d\b|\bh?sbs\b|\bh?ou\b|half[- ]?sbs)""")
/** A film in 3D, by the markers its file name or title carries (3D, SBS, OU). */
val Item.is3D: Boolean get() = MARKED_3D.containsMatchIn(name)

/** One of the server's dates. */
private fun moment(iso: String?): Instant? = iso?.let { runCatching { OffsetDateTime.parse(it).toInstant() }.getOrNull() }

/** Added in the last week and not yet started. */
val Item.isNew: Boolean get() = !played && positionTicks == 0L && moment(dateCreated)?.isAfter(Instant.now().minus(Duration.ofDays(7))) == true

/** The day any device last played it, where this one is. */
fun Item.lastPlayedOn(zone: ZoneId): LocalDate? = moment(lastPlayed)?.atZone(zone)?.toLocalDate()

/** Whether any device has played it since [ms], a time by this one's clock. */
fun Item.playedSince(ms: Long): Boolean = moment(lastPlayed)?.isAfter(Instant.ofEpochMilli(ms)) == true
