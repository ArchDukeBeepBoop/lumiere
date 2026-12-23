package app.lumiere.android.api

/** A library's orders. [by] is the Mac's name for each. */
enum class LibraryOrder(val label: String, val by: String, val descending: Boolean) {
    Title("A–Z", "SortName", false),
    Added("Recently Added", "DateCreated", true),
    Released("Release Date", "ProductionYear,PremiereDate", true),
    Rated("Rating", "CommunityRating", true),
    Watched("Recently Watched", "DatePlayed", true),
}

/** What is chosen over a library's grid. [from] is the A–Z jump, [named] what is typed in the search field. */
data class LibraryQuery(
    val order: LibraryOrder = LibraryOrder.Title,
    val genre: String? = null,
    val unwatched: Boolean = false,
    val starred: Boolean = false,
    val from: String? = null,
    val named: String = "",
) {
    /** The order it is read in: a letter is a place in the order of names. */
    val sorted: LibraryOrder get() = if (from != null) LibraryOrder.Title else order

    /** The library as it opens, with nothing chosen. */
    val plain: Boolean get() = this == LibraryQuery()

    /** What is remembered of it once the page is left. */
    val lasting: LibraryQuery get() = copy(from = null, named = "")
}

/** A library's titles, [count] of them from [start], as [q] asks. */
suspend fun Server.library(userId: String, id: String, start: Int, count: Int, q: LibraryQuery): List<Item> =
    libraryPage(userId, id, start, count, q.sorted.by, q.sorted.descending, q.genre, q.unwatched, q.starred, q.from,
        search = q.named.ifBlank { null })
