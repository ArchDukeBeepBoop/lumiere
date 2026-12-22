package app.lumiere.android.spatial

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.lumiere.android.ui.Palette

/**
 * Something in the room to point at and pinch, as Horizon OS asks of every
 * control (docs/QUEST_PLAN.md §5): it lights and lifts a little under the
 * pointer before the pinch, in its own [shape], the light gathered where the
 * pointer is, as visionOS lights what you look at. [rest] is how lit it is with
 * nothing pointing at it.
 */
internal fun Modifier.pointed(shape: Shape, rest: Float = 0f, label: String? = null, onClick: () -> Unit): Modifier = composed {
    val hover = remember { MutableInteractionSource() }
    val over by hover.collectIsHoveredAsState()
    val lift by animateFloatAsState(if (over) Pointed.LIFT else 1f, label = "pointed")
    // Where the pointer is on it, read only while drawing: following it redraws, it never recomposes.
    val at = remember { mutableStateOf(Offset.Unspecified) }
    val ink = Palette.textPrimary
    graphicsLayer { scaleX = lift; scaleY = lift }.clip(shape)
        .pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { at.value = it.position } } }
        }
        .drawBehind {
            drawRect(ink.copy(alpha = Pointed.light(rest, over)))
            if (over) drawRect(Brush.radialGradient(listOf(ink.copy(alpha = Pointed.GLARE), ink.copy(alpha = 0f)),
                center = Pointed.glareAt(at.value.x, at.value.y, size.width, size.height), radius = size.maxDimension * 0.6f))
        }
        .hoverable(hover).clickable(onClickLabel = label, onClick = onClick)
}

/** How a pointed-at control looks. Pure, so it's tested without a headset. */
internal object Pointed {
    const val LIFT = 1.05f
    /** Brighter by this much under the pointer. */
    const val OVER = 0.14f
    /** The smallest thing to aim at, and a film's main controls (Horizon OS's 48 and 60 dp). */
    const val TARGET_DP = 48
    const val PRIMARY_DP = 60

    fun light(rest: Float, over: Boolean): Float = (if (over) rest + OVER else rest).coerceIn(0f, 1f)

    /** The light gathered under the pointer, over and above [OVER]. */
    const val GLARE = 0.12f

    /** Where that light sits on a control [w] × [h]: under the pointer, kept on it; its middle before the pointer is known. */
    fun glareAt(x: Float, y: Float, w: Float, h: Float): Offset =
        if (x.isNaN() || y.isNaN()) Offset(w / 2, h / 2) else Offset(x.coerceIn(0f, w), y.coerceIn(0f, h))
}

/** A line dragged along: where in the film, how loud. Pure, so it's tested without a headset. */
internal object Slide {
    /** How far along a line [width] wide a pinch at [x] is, 0 to 1. */
    fun fraction(x: Float, width: Float): Float = if (width <= 0f) 0f else (x / width).coerceIn(0f, 1f)
}

/**
 * A thin line filled to [fraction], pinched anywhere or dragged along: [onMove]
 * as the pinch moves, [onDone] where it lets go. Its thumb shows under the
 * pointer and while held. With [live] false a pinch does nothing but [onMiss]
 * (the film's faded bar, which a first pinch only wakes). Ahead of the fill,
 * paler, what has arrived ([buffered]); a break in the line at each of [ticks].
 */
@Composable
internal fun SlideLine(
    fraction: Float, modifier: Modifier = Modifier, live: () -> Boolean = { true }, onMiss: () -> Unit = {},
    buffered: Float = 0f, ticks: List<Float> = emptyList(), onMove: (Float) -> Unit = {}, onDone: (Float) -> Unit,
) {
    val hover = remember { MutableInteractionSource() }
    val over by hover.collectIsHoveredAsState()
    var held by remember { mutableStateOf<Float?>(null) }
    val isLive by rememberUpdatedState(live)
    val miss by rememberUpdatedState(onMiss)
    val move by rememberUpdatedState(onMove)
    val done by rememberUpdatedState(onDone)
    val at = (held ?: fraction).coerceIn(0f, 1f)
    val ground = Palette.textMuted.copy(alpha = 0.5f)
    val ahead = Palette.textPrimary.copy(alpha = 0.32f)
    val fill = Palette.textPrimary
    val gap = Palette.canvas
    val thick by animateFloatAsState(if (over || held != null) 8f else 5f, label = "line")
    val thumb by animateFloatAsState(if (over || held != null) 1f else 0f, label = "thumb")
    Box(modifier.hoverable(hover).pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            if (!isLive()) { miss(); return@awaitEachGesture }
            var f = Slide.fraction(down.position.x, size.width.toFloat())
            held = f; move(f)
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                f = Slide.fraction(change.position.x, size.width.toFloat())
                held = f; move(f)
                if (!change.pressed) break
                change.consume()
            }
            held = null
            done(f)
        }
    }.drawBehind {
        val h = thick.dp.toPx()
        val y = (size.height - h) / 2
        val round = CornerRadius(h / 2)
        drawRoundRect(ground, Offset(0f, y), Size(size.width, h), round)
        if (buffered > at) drawRoundRect(ahead, Offset(0f, y), Size(size.width * buffered.coerceAtMost(1f), h), round)
        drawRoundRect(fill, Offset(0f, y), Size(size.width * at, h), round)
        // Chapters: a narrow break in the line where each begins, as Apple's player segments its own.
        val w = 2.5f.dp.toPx()
        ticks.forEach { t -> drawRect(gap, Offset(size.width * t - w / 2, y - 1f), Size(w, h + 2f)) }
        if (thumb > 0f) {
            drawCircle(gap.copy(alpha = 0.35f), (9.dp.toPx() + 2.dp.toPx()) * thumb, Offset(size.width * at, size.height / 2))
            drawCircle(fill, 9.dp.toPx() * thumb, Offset(size.width * at, size.height / 2))
        }
    })
}
