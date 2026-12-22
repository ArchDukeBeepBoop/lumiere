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
import kotlin.math.pow

/**
 * The theater's one material, as visionOS has one glass: the film's bar, its menus, Where to Watch
 * and the pause card are the same smoked glass, a shade lighter at the top, as if lit from above,
 * under a hairline rim that is brightest along the upper edge. It is dense enough for its words to
 * read with a white sky behind it, since a panel here can't blur the room behind it. Corners nest: a row
 * inside a panel is rounded by the panel's radius less the gap between them. Panels ease in rather
 * than blink on, and don't move at all with Reduce Motion. The numbers are pure, so they're tested.
 */
internal object Glass {
    /** The film's bar, the other panels, and the pause card. */
    const val BAR_DP = 36
    const val PANEL_DP = 28
    const val CARD_DP = 32
    /** How opaque the glass is at its top and at its foot. */
    const val TOP_ALPHA = 0.94f
    const val FOOT_ALPHA = 0.92f
    /** How much lighter its top is than its foot, toward white. */
    const val LIFT = 0.04f
    /** The rim's brightness at the top edge and at the foot. */
    const val RIM_TOP = 0.20f
    const val RIM_FOOT = 0.05f
    /** Easing in: how long, and from how far below. */
    const val ARRIVE_MS = 220
    const val ARRIVE_RISE_DP = 10

    /** A corner [gap] in from another: rounded by what is left of the outer one, never sharper than [min]. */
    fun inner(outer: Int, gap: Int, min: Int = 8): Int = (outer - gap).coerceAtLeast(min)

    fun top(canvas: Color): Color = lerp(canvas, Color.White, LIFT).copy(alpha = TOP_ALPHA)
    fun foot(canvas: Color): Color = canvas.copy(alpha = FOOT_ALPHA)

    /** [c] laid over an opaque [under], as the headset blends a panel over the room. */
    fun over(c: Color, under: Color): Color = Color(
        c.red * c.alpha + under.red * (1 - c.alpha), c.green * c.alpha + under.green * (1 - c.alpha),
        c.blue * c.alpha + under.blue * (1 - c.alpha))

    /** WCAG's relative luminance. */
    fun luminance(c: Color): Double {
        fun lin(v: Float): Double = if (v <= 0.04045f) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    }

    /** WCAG's contrast ratio between two opaque colours, 1 to 21. */
    fun contrast(a: Color, b: Color): Double {
        val (hi, lo) = luminance(a).let { la -> luminance(b).let { lb -> maxOf(la, lb) to minOf(la, lb) } }
        return (hi + 0.05) / (lo + 0.05)
    }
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

/** A panel easing in as it opens: up from a little below, out of nothing; at once with Reduce Motion. */
@Composable
internal fun Modifier.arrive(): Modifier {
    val shown = remember { Animatable(if (Motion.reduced) 1f else 0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(Motion.ms(Glass.ARRIVE_MS), easing = FastOutSlowInEasing)) }
    val rise = with(LocalDensity.current) { Glass.ARRIVE_RISE_DP.dp.toPx() }
    return graphicsLayer { alpha = shown.value; translationY = (1f - shown.value) * rise }
}

/** A panel's close key: a round ×, 48 dp to aim at, lit under the pointer. */
@Composable
internal fun CloseKey(onClick: () -> Unit) {
    Box(Modifier.size(Pointed.TARGET_DP.dp).pointed(CircleShape, rest = 0.10f, label = "Close", onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(Symbols.close, "Close", Modifier.size(20.dp), tint = Palette.textPrimary)
    }
}

/** A clear slot [width] dp wide for a row's tick, chosen or not, so every row's words start in one line. */
@Composable
internal fun TickSlot(on: Boolean, width: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(width.dp, 24.dp), contentAlignment = Alignment.CenterStart) {
        if (on) Icon(Symbols.check, null, Modifier.size(20.dp), tint = Palette.accent)
    }
}
