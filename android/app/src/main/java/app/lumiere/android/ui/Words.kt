package app.lumiere.android.ui

import app.lumiere.android.Flavor
import app.lumiere.android.api.Item
import app.lumiere.android.api.isNew

/** "1 song", "12 songs". */
fun counted(n: Int, one: String): String = if (n == 1) "1 $one" else "$n ${one}s"

/** "AN" for Ann North: what an artist with no photo is drawn as. */
fun initials(name: String): String = name.split(' ').mapNotNull { it.firstOrNull()?.uppercaseChar() }.take(2).joinToString("")

/** The line under a title in Up Next: how it goes on, which episode it is, and how long is left. */
fun upNextLine(item: Item): String {
    if (!item.isEpisode) return item.timeLeft ?: item.year?.toString().orEmpty()
    val how = if (item.timeLeft != null) "Resume" else if (item.isNew) "New" else if (!item.played) "Next" else null
    return listOfNotNull(how, item.episodeLabel, item.timeLeft ?: item.name.ifEmpty { null }).joinToString(" · ")
}

/** What stands over an episode's name: "Episode 4 · 24 min", or how much of it is left. */
fun episodeCaption(episode: Item): String = listOfNotNull(episode.indexNumber?.let { "Episode $it" } ?: "Special", episode.timeLeft ?: episode.length).joinToString(" · ")

/** What the button that plays a title says. */
fun playWords(item: Item): String = listOfNotNull(if (item.positionTicks > 0) "Resume" else "Play", item.episodeLabel).joinToString(" ")

/** A name to sort by, its numbers by their size: "Part 2" before "Part 10". */
internal fun byNumber(name: String): String = name.lowercase().replace(Regex("\\d+")) { it.value.trimStart('0').padStart(12, '0') }

/** "1.4 GB", "820 MB". */
fun sizeInWords(bytes: Long): String = if (bytes >= 1_000_000_000L) "%.1f GB".format(bytes / 1e9) else "${bytes / 1_000_000} MB"

/** What this device's own files go by. */
val ON_DEVICE = if (Flavor.phone) "On This Phone" else "On This Device"

/** Whose a song is. A file of this device's that names nobody is said to be from here. */
fun byWhom(song: Item): String = song.artistLine.ifEmpty { if (song.onPhone) ON_DEVICE else "" }
