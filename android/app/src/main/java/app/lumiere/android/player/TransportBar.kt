package app.lumiere.android.player

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.Motion
import app.lumiere.android.api.Item
import app.lumiere.android.api.clock
import app.lumiere.android.api.clockLeft
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TimeNow
import app.lumiere.android.ui.pointerTap
import java.text.DateFormat
import java.util.Date

private val digits = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum", color = Color.White.copy(alpha = 0.92f))

/**
 * The TV's transport, at the foot of the picture: the title over a thin bar, round buttons at its right, the time gone and
 * the time left under it. While scrubbing the picture dims, and the time and the chapter ride above the playhead.
 */
@Composable
internal fun TvTransport(item: Item?, transport: Transport, speed: Float, lift: Dp) {
    val shown = transport.scrubbing ?: transport.position
    val duration = transport.duration
    Box(Modifier.fillMaxSize()) {
        if (transport.scrubbing != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        // Deep enough for white words over a bright scene, and as high as they are.
        Box(Modifier.fillMaxSize().padding(bottom = lift).background(Brush.verticalGradient(0.5f to Color.Transparent, 0.72f to Color.Black.copy(alpha = 0.45f), 1f to Color.Black.copy(alpha = 0.85f))))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = 56.dp, end = 56.dp, bottom = 34.dp + lift)) {
            // The time over the playhead stands where these do.
            Row(Modifier.alpha(if (transport.scrubbing != null) 0f else 1f), verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text(item?.heading.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Color.White))
                    item?.episodeLine?.let { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = TextStyle(fontSize = 14.sp, color = Color.White.copy(alpha = 0.7f))) }
                }
                Buttons(transport)
            }
            Spacer(Modifier.height(14.dp))
            Bar(item, transport, shown)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (transport.playing && transport.scrubbing == null) Symbols.play else Symbols.pause, null,
                    Modifier.size(14.dp), tint = Color.White.copy(alpha = 0.85f))
                Spacer(Modifier.width(6.dp))
                Text(clock(shown.toDouble()), style = digits)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    chapterAt(item, shown)?.let { Text(it, style = digits.copy(color = Color.White.copy(alpha = 0.6f)), maxLines = 1) }
                }
                if (duration > 0) Text("Ends at " + endsAt((duration - shown) / speed.coerceAtLeast(0.1f)), style = digits.copy(color = Color.White.copy(alpha = 0.75f)))
                Spacer(Modifier.width(14.dp))
                if (duration > 0) Text(clockLeft((duration - shown).toDouble()), style = digits)
            }
        }
    }
}

private fun endsAt(secondsLeft: Float): String =
    DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + (secondsLeft * 1000).toLong()))

/** The round buttons, the chosen one named above them. */
@Composable
private fun Buttons(transport: Transport) {
    val buttons = transport.buttons
    Column(horizontalAlignment = Alignment.End) {
        Text(buttons.getOrNull(transport.zone)?.label.orEmpty(), Modifier.padding(bottom = 6.dp), style = digits.copy(fontSize = 13.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            buttons.forEachIndexed { i, b ->
                val chosen = i == transport.zone
                // A dark disc, so the button holds on any picture. The Quest's pointer presses it directly.
                Box(Modifier.pointerTap(onClick = b.action).size(40.dp)
                    .background(if (chosen) Color.White else Palette.overFilm, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(b.symbol, b.label, Modifier.size(20.dp), tint = if (chosen) Color.Black else Color.White)
                }
            }
        }
    }
}

/** The bar: the lamp's colour for what has played, grey for what has arrived, a gap where each chapter begins. */
@Composable
private fun Bar(item: Item?, transport: Transport, shown: Float) {
    val scrubbing = transport.scrubbing != null
    val thick by animateDpAsState(if (scrubbing || transport.zone == -1) 10.dp else 6.dp, tween(Motion.ms(150)), label = "bar")
    BoxWithConstraints(Modifier.fillMaxWidth().height(10.dp), contentAlignment = Alignment.CenterStart) {
        val w = maxWidth
        fun at(seconds: Float): Dp = if (transport.duration > 0) w * (seconds / transport.duration).coerceIn(0f, 1f) else 0.dp
        Box(Modifier.fillMaxWidth().height(thick).clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.3f))) {
            Box(Modifier.width(at(transport.ready)).fillMaxHeight().background(Color.White.copy(alpha = 0.45f)))
            Box(Modifier.width(at(shown)).fillMaxHeight().background(Palette.accent))
            item?.chapters?.filter { it.startSeconds > 1 }?.forEach { c ->
                Box(Modifier.offset(x = at(c.startSeconds.toFloat())).width(2.dp).fillMaxHeight().background(Color.Black.copy(alpha = 0.55f)))
            }
        }
        // Drawn over the bar's own thin box rather than inside it, so that they keep their height.
        if (scrubbing) {
            Box(Modifier.offset(x = at(shown) - 1.dp).wrapContentHeight(unbounded = true).width(2.dp).height(22.dp).background(Color.White, RoundedCornerShape(1.dp)))
            Column(Modifier.over(at(shown)).widthIn(max = 320.dp).wrapContentHeight(Alignment.Bottom, unbounded = true).offset(y = (-22).dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text(clock(shown.toDouble()), style = digits.copy(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold))
                chapterAt(item, shown)?.let { Text(it, style = digits.copy(color = Color.White.copy(alpha = 0.75f)), maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
        transport.jump?.let { jump ->
            Row(Modifier.over(at(shown)).wrapContentHeight(Alignment.Bottom, unbounded = true).offset(y = (-18).dp)
                .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                jump.symbol?.let { Icon(it, null, Modifier.size(14.dp), tint = Color.White) }
                Text(jump.text, style = digits.copy(color = Color.White))
            }
        }
    }
}

/** Centred over [along] the bar, by its own width, as far as the bar's ends let it. */
private fun Modifier.over(along: Dp) = layout { measurable, given ->
    val words = measurable.measure(given.copy(minWidth = 0))
    layout(given.maxWidth, words.height) { words.place(leftOf(along.roundToPx(), words.width, given.maxWidth), 0) }
}

/** Where something [wide] begins to stand centred over [along] a bar [whole] long, never past its ends. */
internal fun leftOf(along: Int, wide: Int, whole: Int): Int = (along - wide / 2).coerceIn(0, (whole - wide).coerceAtLeast(0))

/** Paused and left alone: the picture dimmed, what this is at the lower left, the time at the upper right. */
@Composable
internal fun PauseScreen(item: Item?) {
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f))
        .background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)))) {
        Box(Modifier.align(Alignment.TopEnd).padding(top = 30.dp, end = 56.dp)) { TimeNow() }
        if (item != null) Column(Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 48.dp).fillMaxWidth(0.55f),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.heading, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color.White))
            item.episodeLine?.let { Text(it, maxLines = 1, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Color.White.copy(alpha = 0.8f))) }
            item.overview?.let { Text(it, maxLines = 2, overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = Color.White.copy(alpha = 0.75f))) }
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(Symbols.play, null, Modifier.size(14.dp), tint = Color.White.copy(alpha = 0.7f))
                Text("Press any button", style = TextStyle(fontSize = 13.sp, color = Color.White.copy(alpha = 0.6f)))
            }
        }
    }
}
