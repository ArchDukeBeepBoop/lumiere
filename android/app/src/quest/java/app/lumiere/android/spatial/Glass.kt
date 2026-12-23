package app.lumiere.android.spatial

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.lumiere.android.Motion
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols

/**
 * The one smoked glass every panel in the theater is made of: lighter at the top, with a hairline rim. A panel here
 * can't blur what's behind it, so the glass is dense enough for its words to read with a white sky behind (GlassTest).
 * A row inside a panel is rounded by the panel's radius less the gap between them ([inner]).
 */
internal object Glass {
    /** Corners of the film's bar, the other panels, and the pause card. */
    const val BAR_DP = 36
    const val PANEL_DP = 28
    const val CARD_DP = 32
    /** How opaque the glass is at its top and at its foot. */
    const val TOP_ALPHA = 0.94f
    const val FOOT_ALPHA = 0.92f
    /** How much lighter its top is, toward white. */
    const val LIFT = 0.04f
    /** The rim's brightness at the top edge and at the foot. */
    const val RIM_TOP = 0.20f
    const val RIM_FOOT = 0.05f
    /** How long a panel takes to ease in, and from how far below. */
    const val ARRIVE_MS = 220
    const val ARRIVE_RISE_DP = 10

    /** A corner [gap] in from another: rounded by what is left of the outer one, and never sharp. */
    fun inner(outer: Int, gap: Int): Int = (outer - gap).coerceAtLeast(8)

    fun top(canvas: Color): Color = lerp(canvas, Color.White, LIFT).copy(alpha = TOP_ALPHA)
    fun foot(canvas: Color): Color = canvas.copy(alpha = FOOT_ALPHA)
}

/** The theater's glass under a panel, its corners [radius] dp. */
@Composable
internal fun Modifier.glass(radius: Int): Modifier {
    val canvas = Palette.canvas
    val rim = Palette.textPrimary
    val shape = RoundedCornerShape(radius.dp)
    return clip(shape)
        .drawBehind { drawRect(Brush.verticalGradient(listOf(Glass.top(canvas), Glass.foot(canvas)))) }
        .border(1.dp, Brush.verticalGradient(listOf(rim.copy(alpha = Glass.RIM_TOP), rim.copy(alpha = Glass.RIM_FOOT))), shape)
}

/** A panel easing in as it opens; at once with Reduce Motion. */
@Composable
internal fun Modifier.arrive(): Modifier {
    val shown = remember { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(Motion.ms(Glass.ARRIVE_MS), easing = FastOutSlowInEasing)) }
    val rise = with(LocalDensity.current) { Glass.ARRIVE_RISE_DP.dp.toPx() }
    return graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * rise }
}

/** A panel's close key. */
@Composable
internal fun CloseKey(onClick: () -> Unit) {
    Box(Modifier.size(Pointed.TARGET_DP.dp).pointed(CircleShape, rest = 0.10f, label = "Close", onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Symbols.close, "Close", Modifier.size(20.dp), tint = Palette.textPrimary)
    }
}

/** A slot for a row's tick, kept by every row so their words line up. */
@Composable
internal fun TickSlot(on: Boolean, width: Int) {
    Box(Modifier.size(width.dp, 24.dp), contentAlignment = Alignment.CenterStart) {
        if (on) Icon(Symbols.check, null, Modifier.size(20.dp), tint = Palette.accent)
    }
}
