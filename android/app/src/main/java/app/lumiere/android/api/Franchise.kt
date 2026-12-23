package app.lumiere.android.api

import org.json.JSONObject

/** The title that follows another in its franchise or film series, and the collection that says so. */
data class NextIn(val item: Item, val collection: String, val collectionId: String?)

/** What comes next in a franchise, given its films and shows in order. */
object Franchise {
    fun after(ordered: List<Item>, afterId: String, unwatched: Boolean): Item? {
        val at = ordered.indexOfFirst { it.id == afterId }
        if (at < 0) return null
        val rest = ordered.drop(at + 1)
        return if (unwatched) rest.firstOrNull { !it.played } else rest.firstOrNull()
    }

    /** Whose franchise to ask about, of what was watched lately: each film, and each episode's show once. Each is a question of its own. */
    fun candidates(recent: List<Item>, limit: Int = 8): List<String> =
        recent.asSequence().filter { it.isEpisode || it.type == "Movie" || it.isSeries }
            .map { if (it.isEpisode) it.seriesId ?: it.id else it.id }.distinct().take(limit).toList()
}

/** What follows [item] in its franchise or film series, in the order arranged on the Mac. Null when it is in none, or is the last. */
suspend fun Server.nextInCollection(userId: String, item: Item, unwatched: Boolean = false): NextIn? {
    if (item.type != "Movie" && !item.isSeries) return null
    // An empty answer is the Mac's way to say so.
    val said = ifThere { get("Lumiere/Collections/NextAfter/${item.id}") }?.ifEmpty { null }?.let(::JSONObject) ?: return null
    val name = said.optString("Collection").ifEmpty { return null }
    val collectionId = said.optString("CollectionId").ifEmpty { null }
    if (collectionId != null) {
        val held = inWatchOrder(children(userId, collectionId).filter { it.type == "Movie" || it.isSeries }, watchOrder(collectionId))
        if (held.any { it.id == item.id }) return Franchise.after(held, item.id, unwatched)?.let { NextIn(it, name, collectionId) }
    }
    val next = item(userId, said.getString("Id"))
    return if (unwatched && next.played) null else NextIn(next, name, collectionId)
}
