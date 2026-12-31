package app.lumiere.android.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.music.AlbumArt
import app.lumiere.android.music.cover
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.LocalCardMenu
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Marks
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Stock
import app.lumiere.android.ui.cardPicture

/** How far each card behind the first shows above it. */
private val STEP = 9.dp

/** How tall a library's stack is at [width]: the same for all, so that the names under two side by side stand on one line. */
internal fun stackHeight(width: Dp): Dp = width / Art.RATIO + STEP * 2

/**
 * A library as what its newest [titles] come in: a stack of tickets, of tapes or of volumes, records in their sleeves, a strip
 * of film for loose videos. Only a picture: whatever holds it takes the tap.
 */
@Composable
internal fun LibraryStack(library: Item, titles: List<Item>, cards: String, server: Server, width: Dp) {
    val style = CardStyle.of(library, cards)
    CompositionLocalProvider(LocalCardMenu provides null) {
        Box(Modifier.size(width, stackHeight(width)).clearAndSetSemantics {}, Alignment.BottomCenter) {
            when {
                titles.isEmpty() -> Bare(Marks.of(library, cards), width)
                library.collectionType == "music" -> Drawn(width) { Sleeves(titles, server) }
                library.collectionType.isNullOrEmpty() -> Drawn(width) { Strip(titles, server) }
                style == CardStyle.Poster -> Drawn(width) { Posters(titles, server) }
                else -> for (i in minOf(titles.size, 3) - 1 downTo 0) Box(Modifier.align(Alignment.TopCenter).offset(y = STEP * (2 - i)).behind(i)) {
                    StyledCard(titles[i], style, server, width * (1f - 0.06f * i), blank = i > 0) {}
                }
            }
        }
    }
}

/** Darker the further back it is, within the card's own outline. */
private fun Modifier.behind(place: Int): Modifier = if (place == 0) this else
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent { drawContent(); drawRect(Color.Black.copy(alpha = 0.35f * place), blendMode = BlendMode.SrcAtop) }

/** Nothing in it, or nothing known of it yet. */
@Composable
private fun Bare(mark: ImageVector, width: Dp) = Box(Modifier.size(width, width / Art.RATIO).clip(printedCorner).background(Palette.surface), Alignment.Center) {
    Icon(mark, null, Modifier.size(width * 0.2f), Palette.textMuted)
}

/** Three sleeves, the record half out of the last. */
@Composable
private fun BoxScope.Sleeves(albums: List<Item>, server: Server) {
    val shown = albums.take(3)
    val last = SLEEVE_STEP * (shown.size - 1)
    Box(Modifier.align(Alignment.CenterStart).offset(x = last + 118.dp).size(190.dp).clip(CircleShape).background(Stock.filmBase).drawBehind {
        for (groove in 5..8) drawCircle(Stock.filmHole.copy(alpha = 0.16f), size.minDimension / 2 * groove / 9f, style = Stroke(1.dp.toPx()))
        drawCircle(Stock.label, size.minDimension * 0.17f)
        drawCircle(Stock.filmBase, size.minDimension * 0.025f)
    })
    for (i in shown.indices.reversed()) AlbumArt(cover(shown[i], server, 400), Modifier.offset(x = SLEEVE_STEP * i).size(204.dp).behind(i), corner = 4.dp)
}

private val SLEEVE_STEP = 62.dp

/** A frame and the most of the next, between the sprocket holes. */
@Composable
private fun Strip(videos: List<Item>, server: Server) = Column(Modifier.fillMaxSize().clip(RoundedCornerShape(4.dp)).background(Stock.filmBase)) {
    val edge = Modifier.fillMaxWidth().height(20.dp).drawBehind { sprockets() }
    Box(edge)
    Box(Modifier.fillMaxWidth().height(164.dp).clipToBounds()) {
        videos.take(2).forEachIndexed { i, video ->
            Cover(cardPicture(video, server, CardShape.Wide, LocalFormFactor.current), null, Modifier.offset(x = 296.dp * i).requiredWidth(291.dp).height(164.dp).background(Palette.surface))
        }
    }
    Box(edge)
}

@Composable
private fun Posters(titles: List<Item>, server: Server) = Row(Modifier.fillMaxSize()) {
    titles.take(3).forEach { title ->
        Cover(cardPicture(title, server, CardShape.Poster, LocalFormFactor.current), null, Modifier.width(144.dp).height(204.dp).background(Palette.surface))
    }
}
