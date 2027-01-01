@file:OptIn(ExperimentalComposeUiApi::class)

package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.cards.namesShown

/** The shape of the picture on it. A library's card has its poster. */
internal val HomeRow.Look.shape: CardShape get() = when (this) {
    HomeRow.Look.Poster, HomeRow.Look.Ranked, HomeRow.Look.Cards, HomeRow.Look.Sheets -> CardShape.Poster
    else -> CardShape.Wide
}

/** As wide as lets a whole number of them across the [screen]. */
internal fun HomeRow.Look.cardWidth(screen: Dp): Dp {
    val across = when (this) {
        HomeRow.Look.Poster, HomeRow.Look.Ranked -> 6
        HomeRow.Look.Picture, HomeRow.Look.Frames -> 5
        else -> 4
    }
    return (screen - TvSpace.margin * 2 - TvSpace.cardGap * (across - 1)) / across
}

/** How wide the picture on one is. */
internal fun HomeRow.Look.pictureWidth(screen: Dp): Dp = when (this) {
    HomeRow.Look.Cards, HomeRow.Look.Sheets -> ShelfSizes(tv = true, screen).card * (136f / 432f)
    else -> cardWidth(screen)
}

/** One of Home's rows. Its ends are walls: Right on the last card stays put, and Left on the first opens the menu. */
@Composable
internal fun TvRow(state: AppState, server: Server, row: HomeRow, screen: Dp, at: OnHome) {
    val width = row.look.cardWidth(screen)
    val sizes = remember(screen) { ShelfSizes(tv = true, screen) }
    // Not the nearest: cards differ in width from row to row, and that was often the second.
    val first = remember { WayIn() }
    val comesTo = at.wayInto(row)
    Column(Modifier.fillMaxWidth().padding(top = 6.dp).glassBand()) {
        RowHeading(row, Modifier.padding(start = TvSpace.margin)) {
            Text(row.title, Modifier.alignByBaseline(), style = TvType.row)
            if (row.look == HomeRow.Look.Ranked) Text("By community rating", Modifier.alignByBaseline(), style = MaterialTheme.typography.labelMedium)
        }
        Numbered(row.look == HomeRow.Look.Ranked) {
            LazyRow(Modifier.onPreviewKeyEvent { e ->
                val key = e.nativeKeyEvent
                when {
                    key.action != KeyEvent.ACTION_DOWN -> false
                    // The headset has no menu at the side.
                    key.keyCode == KeyEvent.KEYCODE_DPAD_LEFT && at.along == 0 && !Flavor.quest -> { if (key.repeatCount == 0) state.tvMenuOpen = true; true }
                    else -> false
                }
            }.entered(first), contentPadding = PaddingValues(start = TvSpace.margin, end = TvSpace.margin, top = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(TvSpace.cardGap)) {
                itemsIndexed(row.cards, key = { _, card -> card.key }) { i, card ->
                    Box(Modifier.onFocusChanged { if (it.hasFocus) at.on(row, i) }.focusRequester(at.spot(row.key, i)).then(if (i == comesTo) Modifier.wayIn(first) else Modifier)) {
                        val open = { state.push(card.to()) }
                        when {
                            card.item == null -> PictureCard(card.name, card.picture, server, Modifier.width(width), onClick = open)
                            row.look == HomeRow.Look.Poster || row.look == HomeRow.Look.Ranked -> PosterCard(card, card.item, server, width, (i + 1).takeIf { row.look == HomeRow.Look.Ranked }, open)
                            row.look == HomeRow.Look.Wide -> WideCard(card.item, server, width, open)
                            else -> ShelfCard(state, server, row, card, card.item, sizes, open)
                        }
                    }
                }
            }
        }
    }
}

/** In the headset a row lies on a faint band of glass. It is drawn behind and doesn't clip, so a raised card and its shadow pass its edge. */
private fun Modifier.glassBand(): Modifier = if (!Flavor.quest) this else drawBehind {
    val inset = (TvSpace.margin / 2).toPx()
    drawRoundRect(Color.White.copy(alpha = 0.045f), Offset(inset, 0f), Size(size.width - 2 * inset, size.height), CornerRadius(28.dp.toPx()))
}.padding(vertical = 10.dp)

/** A still, with the title and how it goes on beneath it. */
@Composable
private fun WideCard(item: Item, server: Server, width: Dp, onClick: () -> Unit) {
    var chosen by remember { mutableStateOf(false) }
    val names = namesShown(Prefs.of(LocalContext.current), chosen)
    Column(Modifier.width(width).onFocusChanged { chosen = it.hasFocus }) {
        CardPicture(item, server, CardShape.Wide, over = { if (names) ShowLogo(item, server, chosen) }, onClick = onClick)
        Text(if (names) item.heading else "", Modifier.padding(top = 10.dp), style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Palette.textPrimary),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (names) upNextLine(item) else "", style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The show's logo, low on the left of an episode's still. It grows on the chosen card. */
@Composable
private fun BoxScope.ShowLogo(episode: Item, server: Server, chosen: Boolean) {
    if (!episode.isEpisode || logoOf(episode, server, 300) == null) return
    Box(Modifier.matchParentSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.6f))))
    TitleLogo(episode, server, Modifier.align(Alignment.BottomStart).padding(10.dp).height(if (chosen) 46.dp else 34.dp).fillMaxWidth(if (chosen) 0.65f else 0.55f), 300) { }
}

/** A poster, with its [rank] beside it in a Top 10. Its name shows only while it is chosen, unless there is news of it. */
@Composable
private fun PosterCard(card: HomeCard, item: Item, server: Server, width: Dp, rank: Int?, onClick: () -> Unit) {
    var chosen by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.Bottom) {
        if (rank != null) Text("$rank", Modifier.padding(end = 2.dp),
            style = TextStyle(fontSize = 96.sp, lineHeight = 96.sp, fontWeight = FontWeight.Black, color = Palette.textPrimary.copy(alpha = 0.18f)))
        Column(Modifier.width(width).onFocusChanged { chosen = it.hasFocus }) {
            CardPicture(item, server, CardShape.Poster, onClick = onClick)
            Text(card.name, Modifier.padding(top = 8.dp).graphicsLayer { alpha = if (chosen || (card.caption != null && !RoomTheme.inside)) 1f else 0f }, maxLines = 1,
                overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Palette.textPrimary))
            card.caption?.let { Text(it, style = MaterialTheme.typography.labelMedium, maxLines = 1) }
        }
    }
}
