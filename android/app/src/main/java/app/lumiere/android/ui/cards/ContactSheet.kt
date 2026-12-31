package app.lumiere.android.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.LocalCardMenu
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.QuestGround
import app.lumiere.android.ui.WatchedBar
import app.lumiere.android.ui.cardPicture
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.pressScale

/** What a show's contact sheet holds: up to four of its episodes. [more]: those there is no room for. */
internal class Sheet(val frames: List<Item>, val more: Int, val columns: Int = (frames.size + 1) / 2) {

    companion object {
        const val MOST = 4
        /** Two columns of nothing yet. */
        val waiting = Sheet(emptyList(), 0, 2)

        /** From the first not finished, but always as many as there is room for: a show on its last episode still shows those before it. */
        fun of(episodes: List<Item>): Sheet {
            val next = episodes.indexOfFirst { !it.played }.coerceAtLeast(0)
            val from = minOf(next, maxOf(0, episodes.size - MOST))
            val frames = episodes.drop(from).take(MOST)
            return Sheet(frames, episodes.size - frames.size)
        }
    }
}

private const val HEIGHT = 220f
private const val COVER = 136f
private const val FRAME = 98f * 16f / 9f

/** The width of a sheet of [columns] at [height]. */
internal fun sheetWidth(columns: Int, height: Dp): Dp = height * ((COVER + 16f + columns * (FRAME + 8f)) / HEIGHT)

/**
 * The private room's card: a show's cover, then its episodes as frames, as a sheet of negatives is read. Its shows are a few
 * episodes long and chosen by what is in them, which the frames say and a story does not.
 */
@Composable
internal fun ContactCard(show: Item, sheet: Sheet, server: Server, height: Dp, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    var chosen by remember { mutableStateOf(false) }
    val names = namesShown(Prefs.of(LocalContext.current), chosen)
    val width = sheetWidth(sheet.columns, height)
    val colour = posterColour(show, server)
    Column(Modifier.width(width).onFocusChanged { chosen = it.hasFocus }) {
        Box(Modifier.semantics(mergeDescendants = true) { contentDescription = show.heading }
            .then(if (LocalFormFactor.current.isTv) Modifier else Modifier.pressScale())
            .focusCard({ onFocus(); QuestGround.point(show) }, onClick, RoundedCornerShape(10.dp), LocalCardMenu.current?.let { menu -> { menu(show) } })) {
            Box(Modifier.clearAndSetSemantics {}) { Drawn(width, Size(HEIGHT * (width / height), HEIGHT)) {
                Row(Modifier.fillMaxSize().background(colour.stock).padding(8.dp), Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(COVER.dp, 204.dp).clip(RoundedCornerShape(6.dp))) { FacePoster(Face(show, server, colour, words = false, rated = false)) }
                    repeat(sheet.columns) { column ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            sheet.frames.drop(column * 2).take(2).forEach { Frame(it, server, sheet.more.takeIf { _ -> it.id == sheet.frames.last().id } ?: 0) }
                            // An odd number of frames leaves room for the story.
                            if (sheet.frames.size % 2 == 1 && column == sheet.columns - 1 && names) Text(show.overview.orEmpty(),
                                Modifier.size(FRAME.dp, 98.dp).padding(4.dp), style = Print.words, color = Palette.textSecondary, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } }
        }
        CardName(if (names) show.heading else "", if (names) show.year?.toString().orEmpty() else "")
    }
}

/** An episode on the sheet: its still, its number, and how far you are in it. */
@Composable
private fun Frame(episode: Item, server: Server, more: Int) = Box(Modifier.size(FRAME.dp, 98.dp).clip(RoundedCornerShape(6.dp)).background(Palette.surface)) {
    Cover(cardPicture(episode, server, CardShape.Wide, LocalFormFactor.current), null, Modifier.matchParentSize(), hidden = Prefs.of(LocalContext.current).hides(episode))
    Chip(listOfNotNull(if ((episode.parentIndexNumber ?: 1) > 1) episode.episodeLabel else episode.indexNumber?.toString(), episode.timeLeft ?: episode.length)
        .joinToString(" · "), Modifier.align(Alignment.BottomStart))
    if (more > 0) Chip("+$more", Modifier.align(Alignment.TopEnd))
    episode.progress?.let { WatchedBar(it, Modifier.align(Alignment.BottomStart)) }
}

@Composable
private fun BoxScope.Chip(words: String, modifier: Modifier) {
    if (words.isNotEmpty()) Text(words, modifier.padding(5.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
        style = Print.words, color = Color.White, maxLines = 1)
}

/** What a card without printing says under itself. It keeps its two lines when there is nothing to say, so a row stays level. */
@Composable
internal fun CardName(name: String, line: String) = Column(Modifier.padding(top = if (LocalFormFactor.current.isTv) 14.dp else 6.dp)) {
    Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(line, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
}
