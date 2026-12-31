package app.lumiere.android.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardMarks
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.LocalCardMenu
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.QuestGround
import app.lumiere.android.ui.Stock
import app.lumiere.android.ui.cardPicture
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.pressScale

/** The shapes a title under way, or about to be, is drawn in, each at the size it is laid out. */
internal enum class GoingOn(val size: Size, val outline: Shape) {
    Still(Size(272f, 153f), RoundedCornerShape(10.dp)),
    /** A strip of film: the scene you stopped at, between its sprocket holes. */
    Film(Size(272f, 193f), RoundedCornerShape(4.dp)),
    /** Upright, with a paper band under it that says which episode. */
    Next(Size(136f, 236f), RoundedCornerShape(10.dp)),
    Torn(Size(272f, 153f), RoundedCornerShape(10.dp)),
    Whole(Art.card, TicketShape((432f - 84f) / 432f)),
    Slate(Size(272f, 230f), RoundedCornerShape(8.dp));

    /** How wide it is at [height]. */
    fun width(height: Dp): Dp = height * (size.width / size.height)

    companion object {
        fun of(item: Item, look: ProgressLook): GoingOn {
            val begun = item.progress != null
            return when (look) {
                ProgressLook.Film -> if (begun) Film else Next
                ProgressLook.Ticket -> if (begun) Torn else Whole
                ProgressLook.Slate -> if (begun) Still else Slate
                ProgressLook.Plain -> Still
            }
        }
    }
}

/** What you are part way through, or what comes next, told apart by what it is drawn as. */
@Composable
internal fun GoingOnCard(item: Item, look: ProgressLook, server: Server, height: Dp, onFocus: () -> Unit = {}, onClick: () -> Unit) {
    val shape = GoingOn.of(item, look)
    val width = shape.width(height)
    Box(Modifier.width(width).semantics(mergeDescendants = true) { contentDescription = listOfNotNull(item.heading, item.episodeLine, item.timeLeft).joinToString(", ") }
        .then(if (LocalFormFactor.current.isTv) Modifier else Modifier.pressScale())
        .focusCard({ onFocus(); QuestGround.point(item) }, onClick, shape.outline, LocalCardMenu.current?.let { menu -> { menu(item) } })) {
        Box(Modifier.clearAndSetSemantics {}) { Drawn(width, shape.size) {
            when (shape) {
                GoingOn.Still -> Still(item, server, Modifier.fillMaxSize())
                GoingOn.Film -> Film(item, server)
                GoingOn.Next -> Next(item, server)
                GoingOn.Torn -> Torn(item, server)
                GoingOn.Whole -> Whole(item, server)
                GoingOn.Slate -> Clapper(item, server)
            }
        } }
    }
}

@Composable
private fun Still(item: Item, server: Server, modifier: Modifier, marks: Boolean = true) = Box(modifier.background(Palette.surface)) {
    Cover(cardPicture(item, server, CardShape.Wide, LocalFormFactor.current), null, Modifier.matchParentSize(), hidden = Prefs.of(LocalContext.current).hides(item))
    if (marks) CardMarks(item)
}

@Composable
private fun BoxScope.Film(item: Item, server: Server) = Column(Modifier.fillMaxSize().background(Stock.filmBase)) {
    val edge = Modifier.fillMaxWidth().height(20.dp).drawBehind { sprockets() }
    Box(edge)
    Still(item, server, Modifier.fillMaxWidth().height(153.dp))
    Box(edge)
}

internal fun DrawScope.sprockets() {
    val hole = Size(11.dp.toPx(), 9.dp.toPx()); val pitch = 22.dp.toPx()
    val count = ((size.width - hole.width) / pitch).toInt() + 1
    val start = (size.width - ((count - 1) * pitch + hole.width)) / 2
    repeat(count) { drawRoundRect(Stock.filmHole, Offset(start + it * pitch, (size.height - hole.height) / 2), hole, CornerRadius(2.dp.toPx())) }
}

@Composable
private fun BoxScope.Next(item: Item, server: Server) = Column(Modifier.fillMaxSize()) {
    Box(Modifier.size(136.dp, 204.dp).background(Palette.surface)) {
        Cover(cardPicture(item, server, CardShape.Poster, LocalFormFactor.current), null, Modifier.matchParentSize())
        CardMarks(item)
    }
    // Under the poster and not over it: a poster's own name is often at its foot.
    Box(Modifier.fillMaxSize().background(Stock.label), Alignment.Center) {
        Text(item.episodeLabel ?: item.length ?: item.year?.toString().orEmpty(), style = Print.band, color = Stock.onLabel, maxLines = 1)
    }
}

/** Torn where you stopped, with what is left written on the part that is gone. */
@Composable
private fun BoxScope.Torn(item: Item, server: Server) {
    val at = ProgressLook.tear(item.progress)
    Still(item, server, Modifier.fillMaxSize().clip(TornHalf(at, kept = true)), marks = false)
    Box(Modifier.fillMaxSize().drawWithContent {
        drawContent()
        drawPath(TornHalf.path(size, at, kept = false), Palette.textMuted, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))))
    })
    Box(Modifier.align(Alignment.CenterEnd).width(272.dp * (1 - at) - 14.dp), Alignment.Center) {
        Text(item.timeLeft.orEmpty(), Modifier.padding(horizontal = 8.dp), style = Print.figure, color = Palette.textSecondary, textAlign = TextAlign.Center)
    }
}

internal class TornHalf(private val tear: Float, private val kept: Boolean) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(path(size, tear, kept))

    companion object {
        private const val TEETH = 14
        fun path(size: Size, tear: Float, kept: Boolean) = Path().apply {
            val unit = size.width / 272f
            val line = size.width * tear + if (kept) 0f else 10 * unit
            val outer = if (kept) 0f else size.width - unit
            val corner = (if (kept) 1 else -1) * 10 * unit
            val top = if (kept) 0f else unit; val foot = size.height - top
            moveTo(outer + corner, top)
            for (i in 0..TEETH) lineTo(line + (if (i % 2 == 0) 5 else -5) * unit, top + (foot - top) * i / TEETH)
            lineTo(outer + corner, foot)
            quadraticTo(outer, foot, outer, foot - 10 * unit)
            lineTo(outer, top + 10 * unit)
            quadraticTo(outer, top, outer + corner, top)
            close()
        }
    }
}

/** The figures on a ticket's stub or a clapperboard. One that isn't known is left out. */
internal fun figures(item: Item): List<Pair<String, String>> = listOfNotNull(
    item.parentIndexNumber?.takeIf { it > 0 && item.isEpisode }?.let { "SEASON" to "$it" }, item.indexNumber?.takeIf { item.isEpisode }?.let { "EPISODE" to "$it" })
    .ifEmpty { listOfNotNull(item.year?.let { "YEAR" to "$it" }) } + listOfNotNull(item.runtimeTicks?.let { (it / 600_000_000).toInt() }?.takeIf { it > 0 }?.let { "MINUTES" to "$it" })

@Composable
private fun BoxScope.Whole(item: Item, server: Server) = Row(Modifier.fillMaxSize().background(Stock.label).drawWithContent {
    drawContent()
    perforation((432 - 84).dp.toPx(), Stock.onLabelSoft)
}) {
    val face = Face(item, server, PosterColour(), words = true, rated = false)
    FacePoster(face)
    Column(Modifier.weight(1f).padding(12.dp), Arrangement.spacedBy(4.dp)) {
        Heading(face, Stock.onLabel)
        Text(item.episodeLine ?: face.facts, style = Print.words, color = Stock.onLabelSoft, maxLines = 2)
        Story(face, Modifier.padding(top = 4.dp), Stock.onLabelSoft, lines = 5)
    }
    Column(Modifier.width(84.dp).align(Alignment.CenterVertically), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
        figures(item).take(2).forEach { (name, figure) ->
            Text(name, style = Print.label, color = Stock.onLabelSoft)
            Text(figure, style = Print.figure, color = Stock.onLabel)
        }
    }
}

@Composable
private fun BoxScope.Clapper(item: Item, server: Server) = Column(Modifier.fillMaxSize().background(Palette.surface)) {
    Box(Modifier.fillMaxWidth().height(24.dp).background(Stock.filmBase).clipToBounds().drawBehind {
        val stripe = 26.dp.toPx(); val lean = size.height
        var x = -lean
        while (x < size.width) {
            drawPath(Path().apply { moveTo(x + lean, 0f); lineTo(x + lean + stripe, 0f); lineTo(x + stripe, size.height); lineTo(x, size.height); close() }, Stock.label)
            x += stripe * 2
        }
    })
    Still(item, server, Modifier.fillMaxWidth().height(153.dp))
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        figures(item).forEach { (name, figure) ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(name, style = Print.label, color = Palette.textMuted)
                Text(figure, style = Print.figure, color = Palette.textPrimary)
            }
        }
    }
}
