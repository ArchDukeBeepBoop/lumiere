package app.lumiere.android.ui

import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.libraries
import app.lumiere.android.ui.cards.CardStyle
import app.lumiere.android.ui.cards.ProgressLook

/** How Home's shelves are to look, by Settings and by which room is open. */
internal class Shelves(
    val varied: Boolean = true, val labels: Boolean = true, val notes: Boolean = true, val inRoom: Boolean = false,
    val libraries: List<Item> = emptyList(), private val cards: String = "", val progress: ProgressLook = ProgressLook.Film,
) {
    fun library(id: String?): Item? = libraries.firstOrNull { it.id == id }
    fun cardsIn(library: Item): CardStyle = CardStyle.of(library, cards)
    fun cardOf(item: Item): CardStyle = CardStyle.of(item, library(item.libraryId), cards)
}

internal val AppState.shelves: Shelves
    get() = with(settings) { Shelves(variedShelves, rowLabels, homeNotes, roomOpen, libraries, cardStyles, ProgressLook.inUse(progressLook, roomOpen)) }

/** A library of no kind is folders of loose videos: no posters, no stories, only what was filmed. */
internal val Item.holdsClips: Boolean get() = collectionType.isNullOrEmpty()

private val RANKED = setOf("topfilms", "topseries", "topanime")
private val MIXED = setOf("finish", "series", "because", "pinned")

/**
 * [rows] in more than one shape, by the Mac's rule. A library's own shelf always wears its library's card. Shelves that mix
 * libraries take turns with posters, and a Top 10, which is posters, starts the turns again. In the private room loose videos
 * are frames, and its shows take turns as contact sheets.
 */
internal fun shaped(rows: List<HomeRow>, by: Shelves): List<HomeRow> {
    var cards = false
    fun turn(shape: HomeRow.Look): HomeRow.Look { cards = !cards; return if (cards) shape else HomeRow.Look.Poster }
    return rows.map { row ->
        val kind = row.key.substringBefore(' ')
        val library = by.library(row.key.substringAfter("recent ", ""))
        val look = when {
            library != null && library.holdsClips -> HomeRow.Look.Frames
            kind == "collections" -> HomeRow.Look.Cards
            kind in RANKED -> { cards = false; row.look }
            !by.varied || (library == null && kind !in MIXED) -> row.look
            by.inRoom -> turn(HomeRow.Look.Sheets)
            library == null -> turn(HomeRow.Look.Cards)
            else -> { cards = true; if (by.cardsIn(library) == CardStyle.Poster) HomeRow.Look.Poster else HomeRow.Look.Cards }
        }
        row.copy(look = look, label = if (by.labels) label(kind) else null)
    }
}

/** What kind of row it is, as a printed programme heads its sections. None over what only leads elsewhere. */
internal fun label(kind: String): String? = when (kind) {
    "continue" -> "NOW SHOWING"
    "listed", "nextup" -> "NEXT"
    "finish" -> "NEARLY THERE"
    "series", "franchise" -> "THE SERIES"
    "because" -> "BECAUSE"
    "recent" -> "NEW ARRIVALS"
    "topfilms", "topseries", "topanime" -> "RANKED"
    "pinned", "collections" -> "THE COLLECTION"
    else -> null
}
