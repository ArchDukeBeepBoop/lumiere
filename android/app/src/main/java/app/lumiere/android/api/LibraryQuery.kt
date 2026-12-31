package app.lumiere.android.api

import java.util.Locale

/** A library's orders. [by] is the Mac's name for each, [items] the one its plain list goes by, for those it knows, and [descending] is that list's. */
enum class LibraryOrder(val label: String, val by: String, val items: String? = null, val descending: Boolean = true) {
    Title("A–Z", "Name", "SortName", false),
    Added("Date added", "Added", "DateCreated"),
    Released("Release date", "Released", "ProductionYear,PremiereDate"),
    Watched("Recently watched", "Watched", "DatePlayed"),
    Best("Best rated", "Best"),
    Rated("Rating", "Rated", "CommunityRating"),
    Trending("Trending", "Trending"),
    Month("Popular this month", "Month"),
    Year("Popular this year", "Year"),
    Popular("Most popular", "Popular"),
    Longest("Longest", "Longest"),
}

/** What the titles of a library are told apart by: [key] is the Mac's word. A title has many of [many], so two chosen mean both; of the rest it has one, so two mean either. */
enum class Facet(val title: String, val key: String, val many: Boolean = false) {
    Genre("Genre", "Genres", true), Tag("Tag", "Tags", true), Year("Year", "Years"), Season("Season", "Quarters"), Studio("Studio", "Studios"),
    Format("Format", "Formats"), Status("Status", "Statuses"), Language("Original language", "Languages"), Country("Country", "Countries"),
    Audio("Audio", "Audio", true), Subtitles("Subtitles", "Subtitles", true), Quality("Picture", "Qualities");

    /** [value] as it is said: the Mac gives codes. */
    fun says(value: String): String = when (this) {
        Season -> listOf("Winter", "Spring", "Summer", "Fall").getOrNull((value.toIntOrNull() ?: 0) - 1) ?: value
        Format -> when (value) { "MOVIE" -> "Movie"; "TV_SHORT" -> "Short episodes"; "SPECIAL" -> "Special"; "MUSIC" -> "Music video"; else -> value }
        Status -> value.replaceFirstChar { it.uppercase() }
        Language, Audio, Subtitles -> if (value.length in 2..3) Locale.forLanguageTag(value).getDisplayLanguage(Locale.US).ifEmpty { value } else value
        Country -> if (value.length == 2) Locale.Builder().setRegion(value).build().getDisplayCountry(Locale.US).ifEmpty { value } else value
        else -> value
    }
}

enum class Seen(val label: String) { Unwatched("Unwatched"), Started("Started"), Watched("Watched") }
enum class RunTime(val label: String, val key: String) { Short("Under 30 min", "short"), Medium("30 to 90 min", "medium"), Long("90 min to 2 hours", "long"), Epic("2 hours or more", "epic") }

/** What is chosen over a library's grid. [from] is the A–Z jump, [named] what is typed in the search field. */
data class LibraryQuery(
    val order: LibraryOrder = LibraryOrder.Title,
    val facets: Map<Facet, List<String>> = emptyMap(),
    val seen: Seen? = null,
    val starred: Boolean = false,
    val rated: Int = 0,
    val length: RunTime? = null,
    val incomplete: Boolean = false,
    val from: String? = null,
    val named: String = "",
) {
    val genre: String? get() = facets[Facet.Genre]?.singleOrNull()

    /** The order it is read in: a letter is a place in the order of names. */
    val sorted: LibraryOrder get() = if (from != null) LibraryOrder.Title else order

    /** The library as it opens, with nothing chosen. */
    val plain: Boolean get() = this == LibraryQuery()

    /** What is remembered of it once the page is left. */
    val lasting: LibraryQuery get() = copy(from = null, named = "")

    /** Asked no more than the plain list knows, which is read faster, by an older Mac too, and is what this device keeps a copy of. */
    val simple: Boolean get() = sorted.items != null && (facets.isEmpty() || facets.keys == setOf(Facet.Genre) && genre != null) &&
        seen in setOf(null, Seen.Unwatched) && rated == 0 && length == null && !incomplete

    /** How many things it is narrowed by. */
    val count: Int get() = facets.values.sumOf { it.size } + listOf(seen != null, starred, rated > 0, length != null, incomplete).count { it }

    /** [value] of [facet] chosen, or let go of. */
    fun turned(facet: Facet, value: String): LibraryQuery {
        val now = facets[facet].orEmpty()
        val then = if (value in now) now - value else now + value
        return copy(facets = if (then.isEmpty()) facets - facet else facets + (facet to then))
    }

    /** The order and the search alone. */
    fun widened(): LibraryQuery = LibraryQuery(order, from = from, named = named)

    /** As the Mac's `Lumiere/Libraries/{id}/Titles` is asked. */
    fun asked(): Map<String, String?> = Facet.entries.associate { it.key to facets[it]?.joinToString("|") } + mapOf(
        "SortBy" to sorted.by, "Watch" to seen?.name?.lowercase(), "Length" to length?.key, "MinRating" to rated.takeIf { it > 0 }?.toString(),
        "Favourites" to "true".takeIf { starred }, "Incomplete" to "true".takeIf { incomplete }, "NameFrom" to from, "Named" to named.ifBlank { null })
}

/** A library's titles, [count] of them from [start], as [q] asks. */
suspend fun Server.library(userId: String, id: String, start: Int, count: Int, q: LibraryQuery): List<Item> = if (q.simple) {
    libraryPage(userId, id, start, count, checkNotNull(q.sorted.items), q.sorted.descending, q.genre, q.seen == Seen.Unwatched, q.starred, q.from, search = q.named.ifBlank { null })
} else try {
    items("Lumiere/Libraries/$id/Titles", q.asked() + mapOf("StartIndex" to "$start", "Limit" to "$count"))
} catch (e: ServerError) {
    throw if (e.code == 404) ServerError("Update Lumiere on the Mac to use this order or filter.", 404) else e
}

/** What a library can be narrowed to, and how many of its titles each would leave. */
data class Choice(val value: String, val count: Int)

suspend fun Server.choices(id: String): Map<Facet, List<Choice>> {
    val said = json("Lumiere/Libraries/$id/Choices")
    return Facet.entries.associateWith { facet ->
        said.optJSONArray(facet.key).let { a -> List(a?.length() ?: 0) { a!!.getJSONObject(it) } }.map { Choice(it.getString("Value"), it.getInt("Count")) }
    }.filterValues { it.isNotEmpty() }
}
