package app.lumiere.android.api

import java.util.UUID
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

// What a title's menu and its editor do, in the routes the Mac uses.

suspend fun Server.setFavorite(itemId: String, favorite: Boolean) {
    if (favorite) post("UserFavoriteItems/$itemId") else delete("UserFavoriteItems/$itemId")
}

/** The item exactly as the Mac sends it. */
suspend fun Server.itemJson(userId: String, id: String): JSONObject = json("Users/$userId/Items/$id")

/** Off Continue Watching: the resume point cleared, the title left unwatched. */
suspend fun Server.hideFromContinueWatching(itemId: String) {
    tell("Sessions/Playing/Stopped", itemId, 0, UUID.randomUUID().toString().replace("-", ""), false)
}

/** Looks it up again. The Mac answers when it is done, or says why it could not. */
suspend fun Server.refreshMetadata(itemId: String, replaceAll: Boolean) {
    slowPost("Items/$itemId/Refresh", mapOf(
        "metadataRefreshMode" to "FullRefresh", "imageRefreshMode" to "FullRefresh",
        "replaceAllMetadata" to "$replaceAll", "replaceAllImages" to "$replaceAll",
    ))
}

/** A frame from the file as the picture. The old one stays until the new one is there. */
suspend fun Server.useFrameFromFile(itemId: String) { slowPost("Lumiere/Items/$itemId/Frame") }

suspend fun Server.removeFromLibrary(itemId: String) { delete("Items/$itemId") }

/** To the Mac's Trash and out of the library. */
suspend fun Server.deleteFile(itemId: String) {
    call(Request.Builder().url(url("Items/$itemId", mapOf("permanent" to "true"))).delete().build())
}

/** An artist's songs are hundreds: some at a time, or the address is too long. */
suspend fun Server.addToPlaylist(playlistId: String, ids: List<String>) = ids.chunked(100).forEach {
    post("Playlists/$playlistId/Items", null, mapOf("Ids" to it.joinToString(",")))
}

suspend fun Server.removeFromPlaylist(playlistId: String, id: String) { delete("Playlists/$playlistId/Items", mapOf("EntryIds" to id)) }

/** Whose a new list is. Without it, one made in the private room is kept outside it. */
private fun roomOf(private: Boolean) = mapOf("Room" to if (private) "private" else null)

suspend fun Server.newPlaylist(name: String, ids: List<String>, private: Boolean) {
    // In the address, where the Mac reads them. What it is made with says which room it is in.
    val made = JSONObject(post("Playlists", null, mapOf("Name" to name, "Ids" to ids.take(100).joinToString(",")) + roomOf(private)))
    if (ids.size > 100) addToPlaylist(made.getString("Id"), ids.drop(100))
}

suspend fun Server.addToCollection(collectionId: String, ids: List<String>) {
    post("Collections/$collectionId/Items", null, mapOf("Ids" to ids.joinToString(",")))
}

suspend fun Server.newCollection(name: String, ids: List<String>, private: Boolean) {
    post("Collections", null, mapOf("Name" to name, "Ids" to ids.joinToString(",")) + roomOf(private))
}

/** A candidate from the movie database, for Identify. [raw] is posted back as-is to apply it. */
data class Candidate(val name: String, val year: Int?, val overview: String?, val image: String?, val raw: JSONObject)

suspend fun Server.identifySearch(name: String, year: Int?, series: Boolean): List<Candidate> {
    val body = JSONObject().put("SearchInfo", JSONObject().put("Name", name).apply { year?.let { put("Year", it) } })
    val arr = JSONArray(post("Items/RemoteSearch/${if (series) "Series" else "Movie"}", body))
    return (0 until arr.length()).map { arr.getJSONObject(it) }.map {
        Candidate(it.optString("Name"), if (it.has("ProductionYear")) it.optInt("ProductionYear") else null,
            it.optString("Overview").ifEmpty { null }, it.optString("ImageUrl").ifEmpty { null }, it)
    }
}

suspend fun Server.identifyApply(itemId: String, c: Candidate) { slowPost("Items/RemoteSearch/Apply/$itemId", body = c.raw) }

data class Artwork(val url: String, val width: Int, val provider: String?)

suspend fun Server.remoteArtwork(itemId: String, type: String): List<Artwork> {
    val arr = json("Items/$itemId/RemoteImages", mapOf("type" to type, "limit" to "40")).optJSONArray("Images") ?: JSONArray()
    return List(arr.length()) { arr.getJSONObject(it) }.map {
        Artwork(it.optString("Url"), it.optInt("Width"), it.optString("ProviderName").ifEmpty { null })
    }.filter { it.url.isNotEmpty() }
}

suspend fun Server.applyArtwork(itemId: String, type: String, url: String) {
    post("Items/$itemId/RemoteImages/Download", null, mapOf("type" to type, "imageUrl" to url))
}

suspend fun Server.removeArtwork(itemId: String, type: String) { delete("Items/$itemId/Images/$type") }
