package app.lumiere.android.api

import org.json.JSONObject

/** The title that follows another in its franchise or film series, and the collection that says so. */
data class NextIn(val item: Item, val collection: String, val collectionId: String?)

/**
 * A franchise's order, as the Mac reads it: the collection's titles in My Watch Order
 * (else by year), films and shows only. "Next" is the one after the title you are on;
 * for Home's Continue the Franchise, the first after it not yet watched. Pure, so it's tested.
 */
object Franchise {
    /** A show is watched by its unplayed count, which the server keeps; its own played flag is usually unset. */
    fun watched(i: Item): Boolean = if (i.isSeries) (i.unplayedCount?.let { it == 0 } ?: i.played) else i.played

    fun after(ordered: List<Item>, afterId: String, unwatched: Boolean): Item? {
        val at = ordered.indexOfFirst { it.id == afterId }
        if (at < 0) return null
        val rest = ordered.drop(at + 1)
        return if (unwatched) rest.firstOrNull { !watched(it) } else rest.firstOrNull()
    }

    /**
     * Whose franchise to ask about, from what was watched lately, newest first: a film, or an
     * episode's show (each show once). A show still part-way through is Continue Watching's,
     * so the caller keeps only finished ones. At most [limit], each being one request.
     */
    fun candidates(recent: List<Item>, limit: Int = 8): List<String> =
        recent.asSequence().filter { it.isEpisode || it.type == "Movie" || it.isSeries }
            .map { if (it.isEpisode) it.seriesId ?: it.id else it.id }.distinct().take(limit).toList()
}

/**
 * What follows [item] in its franchise — the server names the collection (an anime franchise in
 * the order it came out, a film series by release), and the collection's own order decides the
 * step. Null when it is in none, nothing follows, or the server is older than the route.
 */
suspend fun Server.nextInCollection(userId: String, item: Item, unwatched: Boolean = false): NextIn? = runCatching {
    if (item.type != "Movie" && !item.isSeries) return@runCatching null
    val o = JSONObject(get("Lumiere/Collections/NextAfter/${item.id}"))
    val name = o.optString("Collection").ifEmpty { return@runCatching null }
    val collectionId = o.optString("CollectionId").ifEmpty { null }
    if (collectionId != null) {
        val members = children(userId, collectionId).filter { it.type == "Movie" || it.isSeries }
        val ordered = inWatchOrder(members, watchOrder(collectionId))
        if (ordered.any { it.id == item.id }) return@runCatching Franchise.after(ordered, item.id, unwatched)?.let { NextIn(it, name, collectionId) }
    }
    val next = item(userId, o.getString("Id"))
    if (unwatched && Franchise.watched(next)) null else NextIn(next, name, collectionId)
}.getOrNull()
