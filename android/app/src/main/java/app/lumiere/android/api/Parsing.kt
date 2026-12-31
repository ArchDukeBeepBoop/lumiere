package app.lumiere.android.api

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.str(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).ifEmpty { null } else null

private fun JSONObject.int(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
private fun JSONObject.long(key: String): Long? = if (has(key) && !isNull(key)) optLong(key) else null

private fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull { optJSONObject(it) }

/**
 * Whether the title in [o] has been watched. A show, a season or a collection has when nothing in it is left to see: its own
 * flag is set only where it was marked as one, and stays set when an episode is added.
 */
fun isWatched(o: JSONObject): Boolean {
    val user = o.optJSONObject("UserData") ?: return false
    val left = user.int("UnplayedItemCount")
    return when {
        left != null && left > 0 -> false
        left == 0 && o.optString("Type") in setOf("Series", "Season", "BoxSet") -> true
        else -> user.optBoolean("Played") || isOver(user.optLong("PlaybackPositionTicks"), o.long("RunTimeTicks"))
    }
}

/** Reads the BaseItem shape. Pure, so it is tested against captured JSON. */
fun parseItem(o: JSONObject): Item {
    val user = o.optJSONObject("UserData")
    val runtime = o.long("RunTimeTicks")
    val place = user?.optLong("PlaybackPositionTicks") ?: 0
    val images = o.optJSONObject("ImageTags")
    val source = o.optJSONArray("MediaSources").objects().firstOrNull()
    val streams = (o.optJSONArray("MediaStreams") ?: source?.optJSONArray("MediaStreams")).objects()
    return Item(
        id = o.optString("Id"),
        name = o.optString("Name"),
        type = o.optString("Type"),
        overview = o.str("Overview"),
        year = o.int("ProductionYear"),
        seriesId = o.str("SeriesId"),
        seriesName = o.str("SeriesName"),
        seasonId = o.str("SeasonId"),
        seasonName = o.str("SeasonName"),
        indexNumber = o.int("IndexNumber"),
        parentIndexNumber = o.int("ParentIndexNumber"),
        runtimeTicks = runtime,
        positionTicks = if (isOver(place, runtime)) 0 else place,
        played = isWatched(o),
        playCount = user?.optInt("PlayCount") ?: 0,
        lastPlayed = user?.str("LastPlayedDate"),
        unplayedCount = user?.int("UnplayedItemCount"),
        primaryTag = images?.str("Primary"),
        thumbTag = images?.str("Thumb"),
        backdropTag = o.optJSONArray("BackdropImageTags")?.optString(0)?.ifEmpty { null },
        parentBackdropId = o.str("ParentBackdropItemId"),
        parentBackdropTag = o.optJSONArray("ParentBackdropImageTags")?.optString(0)?.ifEmpty { null },
        seriesPrimaryTag = o.str("SeriesPrimaryImageTag"),
        officialRating = o.str("OfficialRating"),
        communityRating = if (o.has("CommunityRating") && !o.isNull("CommunityRating"))
            o.optDouble("CommunityRating") else null,
        genres = o.optJSONArray("Genres")?.let { a -> (0 until a.length()).map { a.optString(it) } }
            ?: emptyList(),
        collectionType = o.str("CollectionType"),
        isFolder = o.optBoolean("IsFolder"),
        mediaSourceId = source?.str("Id"),
        streams = streams.map {
            MediaStream(
                index = it.optInt("Index"),
                type = it.optString("Type"),
                language = languageCode(it.str("Language")),
                title = it.str("DisplayTitle") ?: it.str("Title"),
                codec = it.str("Codec"),
                isDefault = it.optBoolean("IsDefault"),
                isExternal = it.optBoolean("IsExternal"),
                width = it.int("Width"), height = it.int("Height"), bitDepth = it.int("BitDepth"), isHdr = it.str("VideoRange") == "HDR",
            )
        },
        libraryId = o.str("TopParentId"),
        album = o.str("Album"),
        albumId = o.str("AlbumId") ?: if (o.optString("Type") == "Audio") o.str("ParentId") else null,
        albumArtist = o.str("AlbumArtist"),
        artists = o.optJSONArray("Artists")?.let { a -> (0 until a.length()).map { a.optString(it) } }
            ?: emptyList(),
        favorite = user?.optBoolean("IsFavorite") ?: false,
        parentId = o.str("ParentId"),
        logoTag = images?.str("Logo"),
        seriesLogoTag = o.str("ParentLogoImageTag"),
        people = o.optJSONArray("People").objects().map {
            Person(it.optString("Id"), it.optString("Name"), it.str("Role"), it.str("Type"), it.str("PrimaryImageTag"))
        },
        studios = o.optJSONArray("Studios").objects().map { it.optString("Name") },
        extraType = o.str("ExtraType"),
        childCount = o.int("ChildCount"),
        dateCreated = o.optString("DateCreated").ifEmpty { null },
        originalTitle = o.str("OriginalTitle"),
        tags = o.optJSONArray("Tags")?.let { a -> List(a.length()) { a.optString(it) } }.orEmpty(),
        episodes = o.int("LumiereEpisodes"), episodesWatched = o.int("LumiereWatched"),
        missing = o.str("LumiereMissing"),
        chapters = o.optJSONArray("Chapters").objects().map {
            Chapter(it.optLong("StartPositionTicks") / TICKS_PER_SECOND.toDouble(), it.str("Name"))
        },
    )
}

/** `{"Items": [...]}` or a bare array, which /Items/Latest answers with. */
fun parseItems(body: String): List<Item> {
    val trimmed = body.trimStart()
    val array = if (trimmed.startsWith("[")) JSONArray(trimmed)
    else JSONObject(trimmed).optJSONArray("Items")
    return array.objects().map(::parseItem)
}

fun parseSegments(body: String): List<Segment> =
    JSONObject(body).optJSONArray("Items").objects().map {
        Segment(
            type = it.optString("Type"),
            startSeconds = it.optLong("StartTicks") / TICKS_PER_SECOND.toDouble(),
            endSeconds = it.optLong("EndTicks") / TICKS_PER_SECOND.toDouble(),
        )
    }
