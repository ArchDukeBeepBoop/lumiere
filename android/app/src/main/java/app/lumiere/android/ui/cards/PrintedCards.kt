package app.lumiere.android.ui.cards

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.RoomTheme
import app.lumiere.android.ui.Stock
import app.lumiere.android.ui.counted

/** Films: a cinema ticket, torn off along its poster. */
@Composable
internal fun BoxScope.TicketCard(face: Face) {
    Row(Modifier.fillMaxSize().background(face.colour.stock).drawWithContent {
        drawContent()
        perforation(Art.posterWidth.toPx(), Palette.textMuted)
    }) {
        FacePoster(face)
        Words(face, 16.dp, lines = 5)
    }
}

/** The dots a ticket is torn along. */
internal fun DrawScope.perforation(x: Float, colour: Color) = drawLine(colour, Offset(x, 13.dp.toPx()), Offset(x, size.height - 13.dp.toPx()),
    1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))

@Composable
private fun Words(face: Face, edge: Dp, lines: Int, modifier: Modifier = Modifier, rating: Boolean = true) =
    Column(modifier.fillMaxSize().padding(horizontal = edge, vertical = 12.dp), Arrangement.spacedBy(4.dp)) {
        Heading(face)
        Facts(face, rating = rating)
        Story(face, Modifier.padding(top = 4.dp), lines = lines)
    }

/** Anime shows: a manga volume, its seasons on the spine, a paper band round its foot. */
@Composable
internal fun BoxScope.VolumeCard(face: Face) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(34.dp).fillMaxHeight().background(rounded(face.colour.shade(PosterColour.SPINE))), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${face.counts?.seasons?.coerceAtLeast(1) ?: 1}", Modifier.padding(top = 6.dp), style = Print.figure, color = Color.White)
            Box(Modifier.padding(vertical = 4.dp).size(18.dp, 1.dp).background(Color.White.copy(alpha = 0.7f)))
            if (face.words) {
                val upright = SpineTitle.characters(face.item.originalTitle)
                if (upright != null) Column(Modifier.fillMaxHeight(), Arrangement.Center, Alignment.CenterHorizontally) {
                    upright.forEach { Text(it, style = Print.upright, color = Color.White) }
                } else Sideways(face.title, 152.dp)
            }
        }
        FacePoster(face) {
            Crease(9.dp)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(28.dp).background(Stock.label)) {
                Box(Modifier.fillMaxWidth().height(3.dp).background(face.colour.shade(PosterColour.STRIPE)))
                Row(Modifier.fillMaxSize().padding(start = 8.dp, end = 8.dp, top = 3.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(face.counts?.let { counted(it.episodes, "episode") } ?: face.item.year?.toString().orEmpty(), style = Print.band, color = Stock.onLabel, maxLines = 1)
                    face.rating?.let { Text(it, style = Print.band, color = Stock.onLabel, maxLines = 1) }
                }
            }
        }
        Box(Modifier.fillMaxSize().background(face.colour.stock)) {
            Words(face, 16.dp, lines = 6, rating = false)
            Crease(12.dp)
        }
    }
}

/** A title along a spine, reading downwards. */
@Composable
internal fun Sideways(text: String, length: Dp) {
    Text(text, Modifier.layout { measurable, _ ->
        // Measured along the spine and placed turned, since a turned text still takes the room it had upright.
        val along = measurable.measure(Constraints.fixedWidth(length.roundToPx()))
        layout(along.height, along.width) { along.place((along.height - along.width) / 2, (along.width - along.height) / 2) }
    }.rotate(90f), style = Print.spine, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Anime films: a cel laid over its own pencil drawing, on the pegs that hold them. */
@Composable
internal fun BoxScope.CelCard(face: Face) {
    val drawing by produceState<ImageBitmap?>(null, face.item.id, face.item.primaryTag) { value = Pencil.of(face.item, face.server) }
    val height = 204.dp - 24.dp - 8.dp
    val width = height * (2f / 3f)
    val words = 12.dp + width + 72.dp + 8.dp
    Box(Modifier.fillMaxSize().background(face.colour.stock)) {
        // The drawing is the picture too, so it is hidden where the picture is.
        if (!RoomTheme.blursCovers) drawing?.let {
            Image(it, null, Modifier.offset(12.dp + 72.dp, 24.dp).size(width, height).drawWithContent {
                drawContent()
                drawRect(Brush.horizontalGradient(0.8f to Color.Transparent, 1f to face.colour.stock))
            }, contentScale = ContentScale.FillBounds, colorFilter = ColorFilter.tint(Stock.pencil))
        }
        FacePoster(face, Modifier.offset(12.dp, 24.dp), width)
        // The sheet the picture is painted on is clear, and catches the light.
        Box(Modifier.size(width + 20.dp, 204.dp).background(Brush.linearGradient(0.30f to Color.Transparent, 0.36f to Color.White.copy(alpha = 0.13f),
            0.46f to Color.White.copy(alpha = 0.13f), 0.52f to Color.Transparent)).drawBehind {
            drawLine(Color.White.copy(alpha = 0.25f), Offset(size.width, 0f), Offset(size.width, size.height), 1.dp.toPx())
        })
        Row(Modifier.offset(words, 8.dp), Arrangement.spacedBy(30.dp)) {
            listOf(28, 10, 28).forEach { Box(Modifier.size(it.dp, 8.dp).background(Stock.peg, RoundedCornerShape(50))) }
        }
        Column(Modifier.offset(words, 28.dp).size(432.dp - words - 12.dp, height - 4.dp), Arrangement.spacedBy(4.dp)) {
            Heading(face)
            Facts(face)
            Story(face, Modifier.padding(top = 4.dp), lines = 6)
        }
    }
}

/** A collection: a box with the backs of what is in it. */
@Composable
internal fun BoxScope.BoxSetCard(face: Face) {
    val shown = face.members.take(5)
    Row(Modifier.fillMaxSize().background(face.colour.stock)) {
        FacePoster(face) { Crease(12.dp, Modifier.align(Alignment.CenterEnd), toLeft = true) }
        if (shown.isNotEmpty()) Row(Modifier.fillMaxHeight().background(Stock.tapeWindow).padding(horizontal = 8.dp), Arrangement.spacedBy(1.5.dp), Alignment.CenterVertically) {
            shown.forEach { member ->
                Column(Modifier.size(26.dp, 188.dp).background(rounded(posterColour(member, face.server).shade(PosterColour.SPINE))).padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    if (face.words) Sideways(member.name, 148.dp)
                    Spacer(Modifier.weight(1f))
                    Text(member.year?.let { "’%02d".format(it % 100) }.orEmpty(), Modifier.padding(bottom = 6.dp), style = Print.label, color = Color.White)
                }
            }
        }
        Column(Modifier.fillMaxSize().padding(12.dp), Arrangement.spacedBy(4.dp)) {
            if (face.words) Text(face.title.removeSuffix(" Collection"), style = Print.title, color = Palette.textPrimary, maxLines = 3, overflow = TextOverflow.Ellipsis)
            val total = maxOf(face.item.childCount ?: 0, face.members.size)
            val films = face.members.isNotEmpty() && face.members.all { it.type == "Movie" }
            if (total > 0) Text(counted(total, if (films) "film" else "title"), style = Print.words, color = Palette.textSecondary)
            Story(face, lines = 4)
        }
    }
}

/** What each corner of a printed card is cut to. */
internal val printedCorner = RoundedCornerShape(5.dp)
