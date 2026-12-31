package app.lumiere.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.isNew
import app.lumiere.android.ui.cards.CardName
import app.lumiere.android.ui.cards.ContactCard
import app.lumiere.android.ui.cards.GoingOn
import app.lumiere.android.ui.cards.GoingOnCard
import app.lumiere.android.ui.cards.ProgressLook
import app.lumiere.android.ui.cards.Sheet
import app.lumiere.android.ui.cards.StyledCard
import app.lumiere.android.ui.cards.namesShown

/** How large a shelf's cards are on this [screen]. */
internal class ShelfSizes(private val tv: Boolean, screen: Dp) {
    /** Two and a part of a third across a TV: a row that is cut off is seen to go on. On a phone one, and the edge of the next. */
    val card: Dp = if (tv) (screen - TvSpace.margin * 2) / 2.4f else minOf(screen - 56.dp, 360.dp)
    val sheet: Dp = if (tv) 172.dp else 180.dp
    val frame: Dp = if (tv) (screen - TvSpace.margin * 2 - TvSpace.cardGap * 4) / 5 else 200.dp

    /** One height for all that is in the row, so that it stands on one line. */
    fun goingOn(shapes: Set<GoingOn>): Dp {
        val alone = shapes.singleOrNull()
        val height = when {
            // As wide as the page, and no wider.
            GoingOn.Whole in shapes && !tv -> card.value * GoingOn.Whole.size.height / GoingOn.Whole.size.width
            alone != null -> alone.size.height
            else -> 200f
        }
        return (height * if (tv) 0.85f else 1f).dp
    }
}

/** What a row's cards are drawn at: the one height of those under way or next. */
@Composable
internal fun goingOnHeight(row: HomeRow, look: ProgressLook, sizes: ShelfSizes): Dp = remember(row, look, sizes) {
    sizes.goingOn(row.cards.mapNotNull { it.item }.map { GoingOn.of(it, look) }.toSet())
}

/** A card of a shelf that isn't posters or stills. */
@Composable
internal fun ShelfCard(state: AppState, server: Server, row: HomeRow, card: HomeCard, item: Item, sizes: ShelfSizes, open: () -> Unit) {
    val shelves = state.shelves
    when (row.look) {
        HomeRow.Look.UpNext -> {
            val height = goingOnHeight(row, shelves.progress, sizes)
            Chosen(Modifier.width(GoingOn.of(item, shelves.progress).width(height))) { names ->
                GoingOnCard(item, shelves.progress, server, height, onClick = open)
                CardName(if (names) item.heading else "", if (names) upNextLine(item) else item.timeLeft.orEmpty())
            }
        }
        HomeRow.Look.Cards -> StyledCard(item, shelves.cardOf(item), server, sizes.card, card.holds, news = card.caption, onClick = open)
        HomeRow.Look.Sheets -> SheetCard(state, server, item, sizes.sheet, open)
        else -> FrameCard(item, server, Modifier.width(sizes.frame), open)
    }
}

/** A loose video in the shape it was filmed. */
@Composable
internal fun FrameCard(item: Item, server: Server, modifier: Modifier, open: () -> Unit) = Chosen(modifier) { names ->
    CardPicture(item, server, CardShape.Wide, onClick = open)
    CardName(if (names) item.heading else "", listOfNotNull(item.length, "New".takeIf { item.isNew }).joinToString(" · "))
}

/** A show's sheet, its episodes asked for once the card is on the screen. */
@Composable
private fun SheetCard(state: AppState, server: Server, show: Item, height: Dp, open: () -> Unit) {
    val id = show.seriesId ?: show.id
    val userId = state.session?.userId ?: return
    val episodes = answer("sheet $id") { server.episodes(userId, id, null) }.value
    // As wide as most are while it is waited for, so that the row doesn't run along as they come.
    ContactCard(show, remember(episodes) { episodes?.let(Sheet::of) ?: Sheet.waiting }, server, height, onClick = open)
}

/** [content] told whether its names may be read, which in the private room may wait until the remote is on it. */
@Composable
internal fun Chosen(modifier: Modifier, content: @Composable (names: Boolean) -> Unit) {
    var chosen by remember { mutableStateOf(false) }
    Column(modifier.onFocusChanged { chosen = it.hasFocus }) { content(namesShown(Prefs.of(LocalContext.current), chosen)) }
}

/** What stands over a row: the kind of row it is, its name, and a sentence about it. */
@Composable
internal fun RowHeading(row: HomeRow, modifier: Modifier, name: @Composable RowScope.() -> Unit) = Column(modifier, Arrangement.spacedBy(1.dp)) {
    row.label?.let { Text(it, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.2.sp, fontSize = 10.5.sp), color = Palette.accent) }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        name()
        if (LocalFormFactor.current.isTv) row.note?.let { Note(it, Modifier.alignByBaseline()) }
    }
    if (!LocalFormFactor.current.isTv) row.note?.let { Note(it) }
}

@Composable
private fun Note(words: String, modifier: Modifier = Modifier) =
    Text(words, modifier, style = MaterialTheme.typography.labelLarge, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
