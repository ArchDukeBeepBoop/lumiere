package app.lumiere.android.spatial

import android.os.SystemClock
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import app.lumiere.android.ui.Palette

/**
 * Something in the room to point at and press. Under the pointer it lifts and lights, brightest where the pointer is.
 * Pressed it gives a little and clicks (Sounds), since a hand feels nothing. [rest] is how lit it is otherwise; one
 * that fills its panel doesn't lift ([lifts]), or its edges would be cut off.
 */
internal fun Modifier.pointed(shape: Shape, rest: Float = 0f, label: String? = null, lifts: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val hover = remember { MutableInteractionSource() }
    val over by hover.collectIsHoveredAsState()
    val pressed by hover.collectIsPressedAsState()
    val lift by animateFloatAsState(if (lifts) Pointed.scale(over, pressed) else 1f, label = "pointed")
    // Read only while drawing, so following the pointer never recomposes.
    val at = remember { mutableStateOf(Offset.Unspecified) }
    val ink = Palette.textPrimary
    graphicsLayer { scaleX = lift; scaleY = lift }.clip(shape)
        .pointerInput(Unit) {
            awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull()?.let { at.value = it.position } } }
        }
        .drawBehind {
            drawRect(ink.copy(alpha = Pointed.light(rest, over, pressed)))
            if (over) drawRect(Brush.radialGradient(listOf(ink.copy(alpha = Pointed.GLARE), ink.copy(alpha = 0f)),
                center = Pointed.glareAt(at.value.x, at.value.y, size.width, size.height), radius = size.maxDimension * 0.6f))
        }
        .hoverable(hover).touched()
        .clickable(interactionSource = hover, indication = LocalIndication.current, onClickLabel = label) { if (Press.counts()) onClick() }
}

/** Each press on it heard (Sounds) and timed (Press). It only watches: the control still sees every event. */
internal fun Modifier.touched(): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent(PointerEventPass.Initial)
            val now = SystemClock.uptimeMillis()
            e.changes.forEach { c ->
                if (c.changedToDownIgnoreConsumed()) { Press.down(now); if (!Press.carrying) Sounds.pressed() }
                else if (c.changedToUpIgnoreConsumed()) Press.up(now)
            }
        }
    }
}

/**
 * Whether a press is a click. A finger wavering at the glass touches twice within [BOUNCE_MS]: the second isn't one.
 * Nor is a press that a closing hand made as it took hold of the panel (Carry).
 */
internal object Press {
    const val BOUNCE_MS = 120L
    /** A press ending this soon after something carried is let go was part of letting go. */
    const val AFTER_CARRY_MS = 400L
    private const val LONG_AGO = Long.MIN_VALUE / 2

    private var downAt = 0L
    private var lastUpAt = LONG_AGO
    private var bounced = false
    /** Told by Carry: carrying now, when the last carry began, and when it was let go. */
    @Volatile var carrying = false
        private set
    @Volatile private var carryFrom = LONG_AGO
    @Volatile private var carryUntil = LONG_AGO

    fun down(now: Long) { bounced = now - lastUpAt < BOUNCE_MS; downAt = now }
    fun up(now: Long) { lastUpAt = now }
    fun carry(now: Long, holding: Boolean) { carrying = holding; if (holding) carryFrom = now else carryUntil = now }

    /** Whether the press ending now is a click. Asked once per press, so a key's click later isn't held to its bounce. */
    fun counts(now: Long = SystemClock.uptimeMillis()): Boolean =
        isClick(downAt, now, bounced, carrying, carryFrom, carryUntil).also { bounced = false }

    fun isClick(downAt: Long, now: Long, bounced: Boolean, carrying: Boolean, carryFrom: Long, carryUntil: Long): Boolean =
        !bounced && !carrying && carryFrom < downAt && now - carryUntil >= AFTER_CARRY_MS

    /** Back to no presses and no carrying, for the tests. */
    internal fun reset() { downAt = 0L; lastUpAt = LONG_AGO; bounced = false; carrying = false; carryFrom = LONG_AGO; carryUntil = LONG_AGO }
}

/** How a pointed-at control looks. */
internal object Pointed {
    const val LIFT = 1.05f
    /** Brighter by this much under the pointer. */
    const val OVER = 0.14f
    /** The smallest thing to aim at, and a film's main controls (Horizon OS's 48 and 60 dp). */
    const val TARGET_DP = 48
    const val PRIMARY_DP = 60
    /** Pressed: this much smaller, and brighter by [PRESSED] again. */
    const val PRESS = 0.95f
    const val PRESSED = 0.14f
    /** The light gathered under the pointer, on top of [OVER]. */
    const val GLARE = 0.12f

    fun light(rest: Float, over: Boolean, pressed: Boolean = false): Float =
        ((if (over) rest + OVER else rest) + (if (pressed) PRESSED else 0f)).coerceIn(0f, 1f)

    fun scale(over: Boolean, pressed: Boolean): Float = if (pressed) PRESS else if (over) LIFT else 1f

    /** Where that light sits on a control [w] by [h]: under the pointer, or its middle before the pointer is known. */
    fun glareAt(x: Float, y: Float, w: Float, h: Float): Offset =
        if (x.isNaN() || y.isNaN()) Offset(w / 2, h / 2) else Offset(x.coerceIn(0f, w), y.coerceIn(0f, h))
}

/** A line dragged along: where in the film, how loud. */
internal object Slide {
    /** How far along a line [width] wide a pinch at [x] is, 0 to 1. */
    fun fraction(x: Float, width: Float): Float = if (width <= 0f) 0f else (x / width).coerceIn(0f, 1f)
}

/**
 * A line filled to [fraction], pressed anywhere or dragged along. [onMove] follows the press and [onDone] is where it lets go.
 * A press that wasn't a click (Press), or was cut short, ends in [onCancel] with where the line stood before. While not [live]
 * a press does nothing but [onMiss]. [buffered] is drawn paler ahead of the fill, and the line breaks at each of [ticks].
 */
@Composable
internal fun SlideLine(
    fraction: Float, modifier: Modifier = Modifier, live: () -> Boolean = { true }, onMiss: () -> Unit = {},
    buffered: Float = 0f, ticks: List<Float> = emptyList(), onMove: (Float) -> Unit = {}, onCancel: (Float) -> Unit, onDone: (Float) -> Unit,
    fill: Color = Palette.textPrimary,
) {
    val hover = remember { MutableInteractionSource() }
    val over by hover.collectIsHoveredAsState()
    var held by remember { mutableStateOf<Float?>(null) }
    val rest by rememberUpdatedState(fraction)
    val isLive by rememberUpdatedState(live)
    val miss by rememberUpdatedState(onMiss)
    val move by rememberUpdatedState(onMove)
    val cancel by rememberUpdatedState(onCancel)
    val done by rememberUpdatedState(onDone)
    val at = (held ?: fraction).coerceIn(0f, 1f)
    val ground = Palette.textMuted.copy(alpha = 0.5f)
    val ahead = Palette.textPrimary.copy(alpha = 0.32f)
    val gap = Palette.canvas
    val thick by animateFloatAsState(if (over || held != null) 8f else 5f, label = "line")
    val thumb by animateFloatAsState(if (over || held != null) 1f else 0f, label = "thumb")
    Box(modifier.hoverable(hover).touched().pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            // A knuckle of the hand that carries the bar.
            if (Press.carrying) return@awaitEachGesture
            if (!isLive()) { miss(); return@awaitEachGesture }
            val before = rest
            var f = Slide.fraction(down.position.x, size.width.toFloat())
            held = f; move(f)
            var letGo = false
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                f = Slide.fraction(change.position.x, size.width.toFloat())
                // A hand carrying the bar moves the line along with the finger on it.
                if (!Press.carrying) { held = f; move(f) }
                // Compose ends a press that was cut short (its panel gone) with an up already consumed.
                if (!change.pressed) { letGo = !change.isConsumed; break }
                change.consume()
            }
            held = null
            if (Press.counts() && letGo) done(f) else cancel(before)
        }
    }.drawBehind {
        val h = thick.dp.toPx()
        val y = (size.height - h) / 2
        val round = CornerRadius(h / 2)
        drawRoundRect(ground, Offset(0f, y), Size(size.width, h), round)
        if (buffered > at) drawRoundRect(ahead, Offset(0f, y), Size(size.width * buffered.coerceAtMost(1f), h), round)
        drawRoundRect(fill, Offset(0f, y), Size(size.width * at, h), round)
        val w = 2.5f.dp.toPx()
        ticks.forEach { t -> drawRect(gap, Offset(size.width * t - w / 2, y - 1f), Size(w, h + 2f)) }
        if (thumb > 0f) {
            drawCircle(gap.copy(alpha = 0.35f), (9.dp.toPx() + 2.dp.toPx()) * thumb, Offset(size.width * at, size.height / 2))
            drawCircle(fill, 9.dp.toPx() * thumb, Offset(size.width * at, size.height / 2))
        }
    })
}
