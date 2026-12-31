package app.lumiere.android.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.isAnime
import app.lumiere.android.ui.cards.CardStyle

/**
 * The libraries' marks, each a small drawing of the thing its titles come in, and those of the lists beside them. One colour:
 * a line 1.5 thick on a grid of 24, and its body a sixth as strong. An Icon's tint colours both.
 */
object Marks {
    /** [body]: closed shapes, lined and lightly filled. [lines]: strokes alone. [solid]: small full shapes. */
    private fun mark(name: String, body: String = "", lines: String = "", solid: String = ""): ImageVector {
        val ink = SolidColor(Color.Black)
        return ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            if (body.isNotEmpty()) addPath(addPathNodes(body), fill = ink, fillAlpha = 0.16f, stroke = ink, strokeLineWidth = 1.5f, strokeLineJoin = StrokeJoin.Round)
            if (lines.isNotEmpty()) addPath(addPathNodes(lines), stroke = ink, strokeLineWidth = 1.5f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            if (solid.isNotEmpty()) addPath(addPathNodes(solid), fill = ink)
        }.build()
    }

    // What a library's titles come in

    val ticket = mark("ticket",
        body = "M4.5 6H13.5A1.6 1.6 0 0 0 16.7 6H19.5A2 2 0 0 1 21.5 8V16A2 2 0 0 1 19.5 18H16.7A1.6 1.6 0 0 0 13.5 18H4.5A2 2 0 0 1 2.5 16V8A2 2 0 0 1 4.5 6Z",
        lines = "M15.1 10V11M15.1 13V14M6.2 10.2H11.4M6.2 13.8H9.4")
    val volume = mark("volume",
        body = "M6.2 2.8H18A1.2 1.2 0 0 1 19.2 4V20A1.2 1.2 0 0 1 18 21.2H6.2A1.2 1.2 0 0 1 5 20V4A1.2 1.2 0 0 1 6.2 2.8Z",
        lines = "M8.4 2.8V21.2M8.4 15.6H19.2M15.9 6.2V11.8M12.4 6.2V9.4")
    val cel = mark("cel",
        body = "M4.2 3.8H19.8A1.4 1.4 0 0 1 21.2 5.2V18.8A1.4 1.4 0 0 1 19.8 20.2H4.2A1.4 1.4 0 0 1 2.8 18.8V5.2A1.4 1.4 0 0 1 4.2 3.8Z",
        lines = "M6.2 7H8.4M15.6 7H17.8M5.8 16.8L9.8 11.8L12.9 15.4L15 13.2L18.2 16.8",
        solid = "M12 5.95A1.05 1.05 0 1 1 12 8.05A1.05 1.05 0 1 1 12 5.95Z")
    val tape = mark("tape",
        body = "M3.9 6H20.1A1.4 1.4 0 0 1 21.5 7.4V16.6A1.4 1.4 0 0 1 20.1 18H3.9A1.4 1.4 0 0 1 2.5 16.6V7.4A1.4 1.4 0 0 1 3.9 6Z",
        lines = "M7.4 9H16.6A.9 .9 0 0 1 17.5 9.9V13.1A.9 .9 0 0 1 16.6 14H7.4A.9 .9 0 0 1 6.5 13.1V9.9A.9 .9 0 0 1 7.4 9ZM10.6 11.5H13.4",
        solid = "M9.2 10.2A1.3 1.3 0 1 1 9.2 12.8A1.3 1.3 0 1 1 9.2 10.2ZM14.8 10.2A1.3 1.3 0 1 1 14.8 12.8A1.3 1.3 0 1 1 14.8 10.2Z")
    /** The unit card, its corner cut, with its number and its two bars. */
    val unit = mark("unit",
        body = "M4 5H16.6L21 9.4V18A1 1 0 0 1 20 19H4A1 1 0 0 1 3 18V6A1 1 0 0 1 4 5Z",
        lines = "M6.4 15.8H12.6M15.2 15.8H17.8M6.4 12.6H9.4",
        solid = "M6.2 7.8H9.8V9.6H6.2Z")
    val boxSet = mark("boxSet",
        body = "M4.2 4H19.8A1.2 1.2 0 0 1 21 5.2V18.8A1.2 1.2 0 0 1 19.8 20H4.2A1.2 1.2 0 0 1 3 18.8V5.2A1.2 1.2 0 0 1 4.2 4Z",
        lines = "M7.5 4V20M12 4V20M16.5 4V20M5.25 7.2V9.6M9.75 7.2V9.6M14.25 7.2V9.6M18.75 7.2V9.6")
    val record = mark("record",
        body = "M12 2.9A9.1 9.1 0 1 1 12 21.1A9.1 9.1 0 1 1 12 2.9Z",
        lines = "M12 8.7A3.3 3.3 0 1 1 12 15.3A3.3 3.3 0 1 1 12 8.7ZM5.9 12A6.1 6.1 0 0 1 12 5.9M18.1 12A6.1 6.1 0 0 1 12 18.1",
        solid = "M12 11A1 1 0 1 1 12 13A1 1 0 1 1 12 11Z")
    /** A strip of film with one frame of it: videos that are nobody's release. */
    val film = mark("film",
        body = "M4 3.8H20A1.2 1.2 0 0 1 21.2 5V19A1.2 1.2 0 0 1 20 20.2H4A1.2 1.2 0 0 1 2.8 19V5A1.2 1.2 0 0 1 4 3.8Z",
        lines = "M2.8 8H21.2M2.8 16H21.2M6.4 5.9H6.5M10.2 5.9H10.3M14 5.9H14.1M17.8 5.9H17.9M6.4 18.1H6.5M10.2 18.1H10.3M14 18.1H14.1M17.8 18.1H17.9")
    /** Card glasses, for a library in 3D. */
    val glasses = mark("glasses",
        body = "M3.4 7.4H20.6A1 1 0 0 1 21.6 8.4V15.4A1 1 0 0 1 20.6 16.4H15.4L13.6 14.6H10.4L8.6 16.4H3.4A1 1 0 0 1 2.4 15.4V8.4A1 1 0 0 1 3.4 7.4Z",
        lines = "M5 9.9H9.2V12.6H5ZM14.8 9.9H19V12.6H14.8Z")

    // The lists kept across them

    /** What is left of a ticket once you have been in. */
    val stub = mark("stub",
        body = "M7 5H17L15.6 6.75L17 8.5L15.6 10.25L17 12L15.6 13.75L17 15.5L15.6 17.25L17 19H7A1.4 1.4 0 0 1 5.6 17.6V6.4A1.4 1.4 0 0 1 7 5Z",
        lines = "M8.6 9H12.2M8.6 12H12.2M8.6 15H10.4")
    /** A running order, and where it is up to. */
    val runningOrder = mark("runningOrder", lines = "M10.4 6.4H20M10.4 12H20M10.4 17.6H20M4.4 12H5.4M4.4 17.6H5.4", solid = "M3.8 3.8L7.8 6.4L3.8 9Z")
    val suitcase = mark("suitcase",
        body = "M4.2 7.6H19.8A1.6 1.6 0 0 1 21.4 9.2V18.2A1.6 1.6 0 0 1 19.8 19.8H4.2A1.6 1.6 0 0 1 2.6 18.2V9.2A1.6 1.6 0 0 1 4.2 7.6Z",
        lines = "M8.8 7.6V5.4A1.2 1.2 0 0 1 10 4.2H14A1.2 1.2 0 0 1 15.2 5.4V7.6M7 7.6V19.8M17 7.6V19.8")
    /** A shelf with a gap in it. */
    val gap = mark("gap", body = "M3.4 5H7.2V17H3.4ZM16.8 5H20.6V17H16.8Z", lines = "M2.4 19.8H21.6M9.8 11H14.2")
    val remote = mark("remote",
        body = "M10.6 2.6H13.4A2.6 2.6 0 0 1 16 5.2V18.8A2.6 2.6 0 0 1 13.4 21.4H10.6A2.6 2.6 0 0 1 8 18.8V5.2A2.6 2.6 0 0 1 10.6 2.6Z",
        lines = "M12 5.6A1.8 1.8 0 1 1 12 9.2A1.8 1.8 0 1 1 12 5.6ZM10.8 13H10.9M13.1 13H13.2M10.8 16.2H10.9M13.1 16.2H13.2")
    val headset = mark("headset",
        body = "M6.4 7H17.6A4 4 0 0 1 21.6 11V13.4A4 4 0 0 1 17.6 17.4H15.8A2.4 2.4 0 0 1 13.9 16.4L12 14.2L10.1 16.4A2.4 2.4 0 0 1 8.2 17.4H6.4A4 4 0 0 1 2.4 13.4V11A4 4 0 0 1 6.4 7Z",
        lines = "M6.2 10.6H8")
    val screen = mark("screen",
        body = "M3.8 4.8H20.2A1.2 1.2 0 0 1 21.4 6V15.4A1.2 1.2 0 0 1 20.2 16.6H3.8A1.2 1.2 0 0 1 2.6 15.4V6A1.2 1.2 0 0 1 3.8 4.8Z", lines = "M8.4 19.8H15.6")
    val sliders = mark("sliders", lines = "M3.6 7H12.2M17.4 7H20.4M3.6 17H6.6M11.8 17H20.4",
        body = "M14.8 4.4A2.6 2.6 0 1 1 14.8 9.6A2.6 2.6 0 1 1 14.8 4.4ZM9.2 14.4A2.6 2.6 0 1 1 9.2 19.6A2.6 2.6 0 1 1 9.2 14.4Z")
    val key = mark("key", body = "M8 7.4A4.6 4.6 0 1 1 8 16.6A4.6 4.6 0 1 1 8 7.4Z", lines = "M12.6 12H21M20.4 12V15.4M16.9 12V14.4")
    val person = mark("person", body = "M12 3.6A4 4 0 1 1 12 11.6A4 4 0 1 1 12 3.6ZM4.6 20.4A7.4 6.2 0 0 1 19.4 20.4Z")
    // The main places

    val house = mark("house", body = "M4.6 10.6L12 4L19.4 10.6V19A1.4 1.4 0 0 1 18 20.4H6A1.4 1.4 0 0 1 4.6 19Z", lines = "M9.8 20.4V14.4H14.2V20.4")
    /** Three spines, the last one leaning. */
    val shelf = mark("shelf", body = "M4 4.4H8V19.6H4ZM8 6.8H12V19.6H8ZM13.4 7.4L17.1 6.2L21 18.4L17.3 19.6Z", lines = "M4 8H8M8 10.2H12M14.6 11.2L18.3 10")
    val lens = mark("lens", body = "M10.6 4A6.6 6.6 0 1 1 10.6 17.2A6.6 6.6 0 1 1 10.6 4Z", lines = "M15.4 15.4L20.2 20.2")
    val bookmark = mark("bookmark", body = "M7.4 3.4H16.6A1.2 1.2 0 0 1 17.8 4.6V20.6L12 16.2L6.2 20.6V4.6A1.2 1.2 0 0 1 7.4 3.4Z")

    /** Every mark, for the test that each one builds. */
    val all get() = listOf(ticket, volume, cel, tape, unit, boxSet, record, film, glasses, stub, runningOrder, suitcase, gap, remote, headset, screen, sliders, key, person, bookmark, house, shelf, lens)

    /** A library's: of the card its titles are drawn on, as chosen in [cards]. */
    fun of(library: Item, cards: String): ImageVector = when {
        library.collectionType == "music" -> record
        ImmersiveTag.isLibrary(library.name) || library.name.contains("3D", ignoreCase = true) -> glasses
        library.collectionType != "movies" && library.collectionType != "tvshows" -> film
        else -> of(CardStyle.of(library, cards)) ?: of(CardStyle.usual(library.collectionType == "tvshows", library.isAnime)) ?: film
    }

    /** None for posters, which are nobody's in particular. */
    private fun of(style: CardStyle): ImageVector? = when (style) {
        CardStyle.Ticket -> ticket
        CardStyle.Volume -> volume
        CardStyle.Cel -> cel
        CardStyle.Tape -> tape
        CardStyle.Unit -> unit
        CardStyle.Box -> boxSet
        CardStyle.Poster -> null
    }
}
