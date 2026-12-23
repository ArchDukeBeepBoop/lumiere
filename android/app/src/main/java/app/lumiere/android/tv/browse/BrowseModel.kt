package app.lumiere.android.tv.browse

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How a row draws its cards. */
enum class CardType { Landscape, Portrait, Circle }

/** What a card and the picture behind the rows need of a title. */
data class BrowseItem(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    /** "PG-13 · 2021 · Drama · 1h 52m" */
    val meta: String? = null,
    val synopsis: String? = null,
    /** Card art for this row's card type; null draws the local placeholder. */
    val cardArt: String? = null,
    /** The hero's backdrop; null draws the local placeholder. */
    val backdrop: String? = null,
    val logo: String? = null,
    /** 0..1 for Continue Watching; null otherwise. */
    val progress: Float? = null,
    /** Seed for the placeholder's colour, so each fake card looks its own. */
    val hue: Float = 0f,
)

data class BrowseRow(
    val id: String,
    val title: String,
    val cardType: CardType,
    val items: List<BrowseItem>,
    val alwaysShowTitle: Boolean = false,
)

/** Where the rows come from: the made-up catalog for now. */
interface Catalog {
    suspend fun rows(): List<BrowseRow>
}

/** Six rows of made-up titles, each with a colour in place of a picture. */
object FakeCatalog : Catalog {
    private val names = listOf("Northern Lights", "The Quiet Year", "Paper Harbour", "Glass Orchard", "Low Tide",
        "Signal Fires", "Saltwater", "The Long Room", "Copper Sky", "Field Notes", "Winter Line", "Open Water",
        "Night Ferry", "Small Hours", "Blue Hour")
    private val genres = listOf("Drama", "Comedy", "Thriller", "Documentary", "Sci-Fi", "Animation")

    private fun item(row: Int, i: Int, progress: Float? = null) = BrowseItem(
        id = "fake-$row-$i",
        title = names[i % names.size],
        subtitle = if (row == 2) "S1 · E${i + 1}" else "${2010 + (i * 3 + row) % 15}",
        meta = listOf(listOf("PG", "PG-13", "R", "TV-14")[(i + row) % 4], "${2010 + (i * 3 + row) % 15}",
            genres[(i + row) % genres.size], "${1 + i % 2}h ${(i * 7) % 60}m").joinToString(" · "),
        synopsis = "A sample title for reviewing the browse screen. Its art is drawn on the device, " +
            "and nothing here comes from the Mac's library.",
        progress = progress,
        hue = ((row * 47 + i * 23) % 360).toFloat(),
    )

    override suspend fun rows(): List<BrowseRow> = listOf(
        BrowseRow("top", "Top Picks", CardType.Landscape, List(15) { item(0, it) }),
        BrowseRow("apps", "Libraries", CardType.Circle, List(15) { item(1, it) }),
        BrowseRow("continue", "Continue Watching", CardType.Landscape, List(15) { item(2, it, progress = (it % 9 + 1) / 10f) },
            alwaysShowTitle = true),
        BrowseRow("films", "Films", CardType.Portrait, List(15) { item(3, it) }),
        BrowseRow("shows", "Shows", CardType.Portrait, List(15) { item(4, it) }),
        BrowseRow("new", "Recently Added", CardType.Landscape, List(15) { item(5, it) }),
    )
}

/** Where the remote is, and was in each row. */
class BrowseState {
    var focusedRow by mutableIntStateOf(0)
    val focusedIndexPerRow = mutableStateMapOf<Int, Int>()
    /** The card whose picture is behind the rows. */
    var heroItem by mutableStateOf<BrowseItem?>(null)
}
