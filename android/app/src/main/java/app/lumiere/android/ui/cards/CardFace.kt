package app.lumiere.android.ui.cards

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.DeviceFontFamilyName
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.counts
import app.lumiere.android.ui.CardMarks
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.cardPicture

/** The cards' measures, the Mac's (Theme+Cards.swift). A card is laid out at this size and drawn at the width it is given. */
internal object Art {
    val card = Size(432f, 204f)
    val posterWidth = 136.dp
    const val RATIO = 432f / 204f
}

/** Narrow and heavy, as on a ticket or a spine. */
internal object Print {
    private val condensed = FontFamily(Font(DeviceFontFamilyName("sans-serif-condensed"), FontWeight.Bold))
    val title = TextStyle(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 27.sp)
    val figure = TextStyle(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    val band = TextStyle(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    val spine = TextStyle(fontFamily = condensed, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    val upright = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 15.sp)
    val words = TextStyle(fontSize = 14.sp, lineHeight = 18.sp)
    val label = TextStyle(fontWeight = FontWeight.Bold, fontSize = 10.sp)
}

/** What a card says and shows of its title. [words]: whether it may be read now, which the private room may put off until the card is chosen. */
internal class Face(val item: Item, val server: Server, val colour: PosterColour, val words: Boolean, val rated: Boolean, val members: List<Item> = emptyList(),
                    private val news: String? = null) {
    val title get() = item.heading
    val counts get() = item.counts
    val rating: String? get() = item.communityRating?.takeIf { rated && it > 0 }?.let { "★ %.1f".format(it) }
    val facts: String get() = news ?: item.episodeLabel ?: counts?.line
        ?: listOfNotNull(item.year?.toString(), item.length, item.genres.firstOrNull()).joinToString(" · ")
}

/** Lays [content] out at the size the cards are drawn for and shows it [width] wide, so that every measure keeps its proportion. */
@Composable
internal fun Drawn(width: Dp, size: Size = Art.card, content: @Composable BoxScope.() -> Unit) {
    val real = LocalDensity.current
    // Much larger words would run out of a card that can't grow with them.
    val scaled = Density(real.density * (width.value / size.width), real.fontScale.coerceAtMost(1.15f))
    Box(Modifier.size(width, width * (size.height / size.width))) {
        CompositionLocalProvider(LocalDensity provides scaled) { Box(Modifier.requiredSize(size.width.dp, size.height.dp), content = content) }
    }
}

/** The title's poster with its marks, [width] by the card's height. */
@Composable
internal fun FacePoster(face: Face, modifier: Modifier = Modifier, width: Dp = Art.posterWidth, over: @Composable BoxScope.() -> Unit = {}) {
    Box(modifier.width(width).height(width * 1.5f).background(Palette.surface)) {
        Cover(cardPicture(face.item, face.server, CardShape.Poster, LocalFormFactor.current), null, Modifier.matchParentSize())
        over()
        CardMarks(face.item)
    }
}

@Composable
internal fun Heading(face: Face, colour: Color = Palette.textPrimary, lines: Int = 2) {
    if (face.words) Text(face.title, style = Print.title, color = colour, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** Its facts, and its rating at the far end. */
@Composable
internal fun Facts(face: Face, colour: Color = Palette.textSecondary, rating: Boolean = true) {
    if (face.words) Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(face.facts, Modifier.weight(1f, fill = false), style = Print.words, color = colour, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (rating) face.rating?.let { Text(it, style = Print.words, color = colour, maxLines = 1) }
    }
}

/** As much of the story as there is room for. */
@Composable
internal fun Story(face: Face, modifier: Modifier = Modifier, colour: Color = Palette.textSecondary, lines: Int) {
    val story = face.item.overview
    if (face.words && story != null) Text(story, modifier, style = Print.words, color = colour, maxLines = lines, overflow = TextOverflow.Ellipsis)
}

/** A shadow at an edge, where one thing meets another. */
@Composable
internal fun Crease(width: Dp, modifier: Modifier = Modifier, dark: Float = 0.4f, toLeft: Boolean = false) {
    val shades = listOf(Color.Black.copy(alpha = dark), Color.Transparent)
    Box(modifier.width(width).fillMaxHeight().background(Brush.horizontalGradient(if (toLeft) shades.asReversed() else shades)))
}

/** The back of a book: darker at its two edges. */
internal fun rounded(colour: Color): Brush = Brush.horizontalGradient(listOf(colour.dimmed(0.6f), colour, colour.dimmed(0.5f)))

private fun Color.dimmed(by: Float) = Color(red * by, green * by, blue * by)

/** A ticket: rounded, with a bite out of each edge where it is to be torn. [tear]: how far along, as a share. */
internal class TicketShape(private val tear: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        // Of its height, since the shape is asked for at the size it is drawn and not at the size it is laid out.
        val bite = size.height * 9f / 204f; val corner = size.height * 12f / 204f; val x = size.width * tear
        val whole = Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(corner))) }
        val bites = Path().apply { listOf(0f, size.height).forEach { y -> addOval(Rect(Offset(x, y), bite)) } }
        return Outline.Generic(Path().apply { op(whole, bites, PathOperation.Difference) })
    }
}

/** A card with two opposite corners cut off. */
internal object Chamfer : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density) = Outline.Generic(path(size, size.height * 16f / 204f))
    fun path(size: Size, cut: Float) = Path().apply {
        moveTo(cut, 0f); lineTo(size.width, 0f); lineTo(size.width, size.height - cut); lineTo(size.width - cut, size.height)
        lineTo(0f, size.height); lineTo(0f, cut); close()
    }
}
