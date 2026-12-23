package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lumiere.android.Device
import app.lumiere.android.Motion
import app.lumiere.android.api.Item
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.delay

// What the phone's spotlight and the TV's have in common.

/** Which of [count] pages is shown. Nothing for a single one. */
@Composable
fun PageDots(count: Int, at: Int, modifier: Modifier = Modifier) {
    if (count > 1) Row(modifier, Arrangement.spacedBy(6.dp)) {
        repeat(count) { Box(Modifier.size(6.dp).background(Color.White.copy(alpha = if (it == at) 1f else 0.35f), CircleShape)) }
    }
}

/**
 * How large or how far along a picture is that moves very slowly, over [ms] from [from] to [to] and back again. Each step is
 * less than a pixel, so fifteen a second look as smooth as the screen's own hundred. Read it only as the picture is drawn.
 */
@Composable
internal fun drift(from: Float, to: Float, ms: Int, still: Boolean = Device.lowMemory || Motion.reduced): State<Float> = produceState(from, from, to, ms, still) {
    if (still) return@produceState
    val began = withFrameMillis { it }
    while (true) { withFrameMillis { value = driftAt(it - began, from, to, ms) }; delay(66) }
}

/** Slowest at either end. */
internal fun driftAt(gone: Long, from: Float, to: Float, ms: Int): Float = from + (to - from) * (1f - cos(PI.toFloat() * (gone % (2L * ms)) / ms)) / 2f

/** "TV Show · Drama · Comedy · 1995". An episode says which one it is. */
internal fun whatItIs(item: Item): String = (listOf(item.episodeLine ?: item.kind) + item.genres.take(2) +
    listOf(item.year?.toString(), item.length.takeIf { !item.isSeries })).filterNotNull().joinToString(" · ")
