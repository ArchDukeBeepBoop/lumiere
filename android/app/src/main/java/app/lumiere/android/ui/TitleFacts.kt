package app.lumiere.android.ui

import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Person
import app.lumiere.android.api.languageName
import app.lumiere.android.api.pictureSize

// What is told of a title and its file, in words.

/** What there is to know of a title, for the foot of its page. */
internal fun factsOf(item: Item): List<Pair<String, String>> = listOfNotNull(
    item.genres.joinToString(", ").ifEmpty { null }?.let { "Genres" to it },
    item.studios.take(3).joinToString(", ").ifEmpty { null }?.let { (if (item.isSeries) "Network" else "Studio") to it },
    item.year?.let { "Released" to "$it" },
    item.officialRating?.let { "Rated" to it },
    item.communityRating?.let { "Rating" to stars(it) },
    item.length?.let { "Length" to it },
)

/** The picture and the languages it plays in. */
internal fun fileFactsOf(streams: List<MediaStream>): List<Pair<String, String>> {
    fun languages(type: String) = streams.filter { it.type == type }.mapNotNull { track -> track.language?.let(::languageName) ?: track.title }.distinct()
        .joinToString(", ").ifEmpty { null }
    val video = streams.firstOrNull { it.type == "Video" }?.run {
        listOfNotNull(codec?.uppercase(), width?.let { "$it × $height" }, bitDepth?.takeIf { it > 8 }?.let { "$it-bit" }, "HDR".takeIf { isHdr }).joinToString(" · ").ifEmpty { null }
    }
    return listOfNotNull(
        video?.let { "Video" to it },
        languages("Audio")?.let { "Audio" to it },
        languages("Subtitle")?.let { "Subtitles" to it },
    )
}

/** What there is to know of the file at a glance: "PG-13", "4K", "HDR", "CC". */
fun badgesOf(item: Item): List<String> {
    val video = item.streams.firstOrNull { it.type == "Video" }
    return listOfNotNull(item.officialRating, pictureSize(video?.width, video?.height), "HDR".takeIf { video?.isHdr == true },
        "CC".takeIf { item.streams.any { it.type == "Subtitle" } })
}

/** The best sound the file has, where it is one of the cinema formats. */
internal fun soundOf(item: Item): String? = item.streams.filter { it.type == "Audio" }.firstNotNullOfOrNull {
    when (it.codec?.lowercase()) {
        "truehd" -> "Dolby TrueHD"
        "eac3" -> "Dolby Digital+"
        "ac3" -> "Dolby Digital"
        "dts", "dca" -> "DTS"
        else -> null
    }
}

/** What someone did on a title: the part they play, or their work on it. */
internal fun partOf(person: Person): String = person.role?.ifBlank { null } ?: if (person.type == "GuestStar") "Guest star" else person.type.orEmpty()

internal fun stars(rating: Double): String = "★ %.1f".format(rating)
