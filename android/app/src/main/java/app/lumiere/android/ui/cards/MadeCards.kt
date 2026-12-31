package app.lumiere.android.ui.cards

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CutCornerShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Stock

/** Shows: a video tape. What is wound on to the right-hand reel is what has been watched. */
@Composable
internal fun BoxScope.TapeCard(face: Face) {
    val counts = face.counts
    val watched = counts?.share ?: if (face.item.played) 1f else face.item.progress ?: 0f
    val said = when {
        counts == null -> if (face.item.played) "Watched" else face.item.timeLeft.orEmpty()
        counts.watched == 0 -> "Not started"
        counts.left == 0 -> "Watched"
        else -> "${counts.watched} of ${counts.episodes} watched"
    }
    Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        FacePoster(face) { Crease(8.dp, Modifier.align(Alignment.CenterEnd), toLeft = true) }
        val shell = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp)
        Column(Modifier.fillMaxWidth().height(192.dp).background(Stock.tapeShell, shell).border(1.dp, Color.White.copy(alpha = 0.10f), shell).padding(horizontal = 12.dp),
            Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
            Column(Modifier.fillMaxWidth().height(118.dp).background(Stock.label, printedCorner).padding(horizontal = 12.dp, vertical = 7.dp), Arrangement.spacedBy(3.dp)) {
                Heading(face, Stock.onLabel, lines = 1)
                Facts(face, Stock.onLabelSoft)
                Box(Modifier.fillMaxWidth().height(3.dp).background(face.colour.shade(PosterColour.STRIPE)))
                Story(face, colour = Stock.onLabelSoft, lines = 2)
            }
            Row(Modifier.fillMaxWidth().height(50.dp).background(Stock.tapeWindow, RoundedCornerShape(8.dp)).padding(horizontal = 16.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Reel(1f - watched)
                Text(said, style = Print.words, color = Color.White.copy(alpha = 0.75f), maxLines = 1)
                Reel(watched)
            }
        }
    }
}

/** A reel with [full] of the tape wound on it. */
@Composable
private fun Reel(full: Float) = Canvas(Modifier.size(46.dp)) {
    val hub = 20.dp.toPx()
    drawCircle(Stock.tapeWound, (hub + 2.dp.toPx() + (size.width - hub - 2.dp.toPx()) * full) / 2)
    drawCircle(Stock.label, hub / 2)
    repeat(6) { tooth ->
        rotate(tooth * 60f) { drawRect(Stock.tapeWindow, Offset(center.x - 1.25.dp.toPx(), center.y - 8.dp.toPx()), Size(2.5.dp.toPx(), 5.dp.toPx())) }
    }
}

/** A card from a game box: its name on a bar, and its figures. */
@Composable
internal fun BoxScope.UnitCard(face: Face) {
    val rating = face.item.communityRating?.let { "%.1f".format(it) } ?: "?"
    val stats = face.counts?.run { listOf("SEASONS" to "$seasons", "EPISODES" to "$episodes", "RATING" to rating, "LEFT" to "$left") }
        ?: listOfNotNull(face.item.year?.let { "YEAR" to "$it" }, face.item.runtimeTicks?.let { "MINUTES" to "${it / 600_000_000}" }, "RATING" to rating)
    Row(Modifier.fillMaxSize().background(face.colour.stock).drawWithContent {
        drawContent()
        drawPath(Chamfer.path(size, 16.dp.toPx()), Stock.brass, style = Stroke(3.dp.toPx()))
    }) {
        FacePoster(face)
        Column(Modifier.fillMaxSize(), Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().height(40.dp).background(face.colour.shade(PosterColour.BAR)).drawBehind {
                drawLine(Stock.brass, Offset(0f, size.height), Offset(size.width, size.height), 1.5.dp.toPx())
            }.padding(horizontal = 12.dp), Alignment.CenterStart) {
                if (face.words) Text(face.title.uppercase(), style = Print.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), Arrangement.spacedBy(8.dp)) {
                val cut = CutCornerShape(topStart = 6.dp, bottomEnd = 6.dp)
                stats.forEach { (name, value) ->
                    Column(Modifier.weight(1f).height(46.dp).background(Palette.surfaceRaised, cut).border(1.dp, Stock.brass.copy(alpha = 0.5f), cut),
                        Arrangement.Center, Alignment.CenterHorizontally) {
                        Text(name, style = Print.label, color = Stock.brass, maxLines = 1)
                        Text(value, style = Print.figure, color = Palette.textPrimary, maxLines = 1)
                    }
                }
            }
            Story(face, Modifier.padding(start = 12.dp, end = 14.dp), lines = 4)
        }
    }
}

/** A record, for an album's sleeve to stand before: its label in the sleeve's colour. */
@Composable
internal fun Disc(colour: PosterColour, modifier: Modifier) = Canvas(modifier) {
    drawCircle(Stock.vinyl)
    listOf(0.92f, 0.80f, 0.68f, 0.56f, 0.46f).forEach { drawCircle(Color.White.copy(alpha = 0.08f), size.width / 2 * it, style = Stroke(1.dp.toPx())) }
    drawCircle(colour.shade(PosterColour.STRIPE), size.width * 0.18f)
    drawCircle(Stock.vinyl, 2.5.dp.toPx())
}
