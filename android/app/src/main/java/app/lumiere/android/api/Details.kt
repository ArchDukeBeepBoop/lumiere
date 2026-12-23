package app.lumiere.android.api

import org.json.JSONArray
import org.json.JSONObject

/** What a title says of itself, as it is edited by hand. [lyrics] is null for anything but a song. */
data class Details(val name: String, val sortName: String, val year: String, val genres: String, val overview: String, val lyrics: String? = null) {
    /** What is different from [was], as the Mac takes it. It leaves alone what it isn't told, and takes null for not told: what was cleared goes as empty words. */
    internal fun changesFrom(was: Details): JSONObject = JSONObject().apply {
        if (name.trim() != was.name) put("Name", name.trim())
        if (sortName.trim() != was.sortName) put("ForcedSortName", sortName.trim())
        if (year != was.year) put("ProductionYear", year.toIntOrNull())
        if (genres != was.genres) put("Genres", JSONArray(genres.split(',').map(String::trim).filter(String::isNotEmpty)))
        if (overview.trim() != was.overview) put("Overview", overview.trim())
    }

    /** What stands in the way of saving it, or null. */
    fun problem(was: Details): String? = when {
        name.isBlank() -> "It needs a title."
        year != was.year && year.length != 4 -> "The year needs four digits."
        else -> null
    }
}

suspend fun Server.details(userId: String, id: String): Details {
    val whole = itemJson(userId, id)
    val item = parseItem(whole)
    return Details(item.name, whole.optString("SortName"), item.year?.toString().orEmpty(), item.genres.joinToString(", "), item.overview.orEmpty(),
        if (item.isAudio) lyrics(id)?.let(::toLrc).orEmpty() else null)
}

suspend fun Server.saveDetails(id: String, was: Details, now: Details) {
    val changes = now.changesFrom(was)
    if (changes.length() > 0) post("Items/$id", changes)
    if (now.lyrics != null && now.lyrics != was.lyrics) saveLyrics(id, now.lyrics)
}
