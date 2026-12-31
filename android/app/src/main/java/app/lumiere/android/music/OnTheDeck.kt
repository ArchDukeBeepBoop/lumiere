package app.lumiere.android.music

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Ambient
import app.lumiere.android.ui.Stock
import kotlin.math.cos
import kotlin.math.sin

/** The strongest colour round [song]'s cover, or null before it is known and for one with none. */
@Composable
internal fun coverColour(song: Item, server: Server?): Color? {
    val context = LocalContext.current
    val colour by produceState<Color?>(null, song.albumId ?: song.id) { value = tryTo { Ambient.average(context, cover(song, server, 120)) }.getOrNull() }
    return colour
}

/** The ground a song is shown on: a tone of its cover, and never the cover itself. */
internal fun toneOf(colour: Color?): Brush = Brush.verticalGradient(listOf(lerp(Color.Black, colour ?: Stock.sleeve, 0.42f), lerp(Color.Black, colour ?: Stock.sleeve, 0.12f)))

/** Where the needle is, as a part of the record's radius: from the outermost groove in to the label. [played]: from 0 to 1. */
internal fun needleAt(played: Double): Float = OUTER - (OUTER - INNER) * (if (played.isNaN()) 0.0 else played.coerceIn(0.0, 1.0)).toFloat()

private const val OUTER = 0.93f
private const val INNER = 0.42f

/** How much wider the sleeve is with its record half out. */
internal const val WITH_RECORD = 1.44f

/**
 * [song]'s sleeve with the record half out of it, playing. The needle goes from the edge to the label as the song does, and the
 * grooves it has been over are lit in the cover's [colour]; it is lifted while nothing is heard. Nothing turns: only the needle
 * moves, twice a second.
 */
@Composable
internal fun OnTheDeck(song: Item, server: Server?, side: Dp, colour: Color?) = Box(Modifier.width(side * WITH_RECORD).height(side), Alignment.CenterStart) {
    val lit = lerp(colour ?: Color.White, Color.White, 0.35f)
    Canvas(Modifier.width(side * WITH_RECORD).height(side)) { record(size.height, needleAt(Music.position / Music.duration), Music.isPlaying, lit) }
    AlbumArt(cover(song, server, 720), Modifier.width(side), 8.dp, song.album, open = true)
}

private fun DrawScope.record(side: Float, needle: Float, down: Boolean, lit: Color) {
    val radius = side * 0.47f
    val middle = Offset(side * WITH_RECORD - radius, side / 2)
    drawCircle(Stock.vinyl, radius, middle)
    listOf(0.86f, 0.79f, 0.72f, 0.65f, 0.58f, 0.51f).forEach { drawCircle(Color.White.copy(alpha = 0.07f), radius * it, middle, style = Stroke(1.dp.toPx())) }
    // What has been played is a band of the record.
    val played = OUTER - needle
    if (played > 0.004f) drawCircle(lit.copy(alpha = 0.34f), radius * (needle + played / 2), middle, style = Stroke(radius * played))
    drawCircle(lit, radius * 0.34f, middle)
    drawCircle(Stock.vinyl, 3.dp.toPx(), middle)
    // The arm, from above the record's right. Its tip rests on the groove, along a line that stays clear of the sleeve.
    val way = Math.toRadians(-14.0)
    val at = if (down) needle else 1.12f
    val tip = middle + Offset(cos(way).toFloat(), sin(way).toFloat()) * (radius * at)
    val foot = middle + Offset(radius * 0.93f, -radius * 0.98f)
    drawCircle(Stock.armFoot, 7.dp.toPx(), foot)
    drawLine(Stock.arm, foot, tip, 2.5.dp.toPx(), StrokeCap.Round)
    drawCircle(Stock.arm, 4.dp.toPx(), tip)
}
