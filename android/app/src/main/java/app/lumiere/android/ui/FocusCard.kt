package app.lumiere.android.ui

import android.view.KeyEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import app.lumiere.android.Device
import app.lumiere.android.Flavor
import app.lumiere.android.Motion

private val cardShape = RoundedCornerShape(10.dp)

/** Clickable, and plainly chosen when the remote is on it: a TV has no pointer to show where that is. */
@Composable
fun Modifier.focusCard(onClick: () -> Unit): Modifier = focusCard({}, onClick)

/** [onFocused]: the remote has arrived. */
@Composable
fun Modifier.focusCard(onFocused: () -> Unit, onClick: () -> Unit): Modifier = focusCard(onFocused, onClick, onMenu = null)

/** [onMenu]: a held OK, or the remote's Menu button. [shape]: the picture's own, for its frame and its shadow. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.focusCard(onFocused: () -> Unit, onClick: () -> Unit, shape: Shape = cardShape, onMenu: (() -> Unit)?): Modifier {
    val tv = LocalFormFactor.current.isTv
    val me = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // Up quickly with a little bounce; down a beat later, and gently. Read only as it is drawn, so a card settling is not
    // composed again for every frame of it.
    val lift = animateFloatAsState(if (focused) 1f else 0f,
        if (focused) spring(dampingRatio = 0.62f, stiffness = 900f) else tween(220, delayMillis = 60), label = "lift")

    val aim = if (Flavor.quest) rememberAim() else null
    // In the headset the raised, lit card is mark enough.
    val ring = if (!focused || Flavor.quest) Color.Transparent else if (tv) Color.White.copy(alpha = 0.9f) else Palette.accent
    val base = (if (aim == null) this else pointedAt(aim, me))
        .zIndex(if (focused) 1f else 0f)
        .graphicsLayer { if (!tv) grow(1.06f, lift.value) else if (aim == null) raise(lift.value, shape) else lean(aim, lift.value, shape) }
        .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused() }
        .clip(shape)
        .then(if (!tv) Modifier else if (aim == null) Modifier.shine(focused) else Modifier.glassy(aim, lift))
        .border(2.dp, ring, shape)
        .keepsPlace(me)
    // Android's own mark for what is chosen is a white haze, over the very picture being looked at.
    val mark = if (tv) null else LocalIndication.current
    if (onMenu == null) return base.clickable(null, mark, onClick = onClick)
    return base.heldOk(onMenu, onClick).combinedClickable(null, mark, onClick = onClick, onLongClick = onMenu)
}

private fun GraphicsLayerScope.grow(to: Float, lift: Float) {
    val size = 1f + (to - 1f) * lift
    scaleX = size; scaleY = size
}

private fun GraphicsLayerScope.within(to: Float): Float = growth(to, size.width / density)

/** How much larger a card [width] dp wide is drawn: [to] times, but never more than 32 dp wider, or a picture as wide as the page would run over its edges. */
internal fun growth(to: Float, width: Float): Float = minOf(to, 1f + 32f / width.coerceAtLeast(1f))

/** Off the page, its shadow under it. */
private fun GraphicsLayerScope.lifted(shadow: Dp, lift: Float, outline: Shape) {
    cameraDistance = 14f * density
    shadowElevation = shadow.toPx() * lift
    shape = outline
}

/** Whether a TV's cards do more than rise. The projector has no power to spare for it. */
private val moves: Boolean get() = !Motion.reduced && !Device.lowMemory

/** Tipped a few degrees the way the remote moved. */
private fun GraphicsLayerScope.raise(lift: Float, outline: Shape) {
    val to = within(Device.focusLift)
    grow(to, lift)
    lifted(22.dp, lift, outline)
    // A wide one tips less, by as much as it grows less.
    val tip = lift * (to - 1f) / (Device.focusLift - 1f)
    if (moves) { rotationY = FocusDirection.dx * 5f * tip; rotationX = -FocusDirection.dy * 4f * tip }
}

/** A light passing across once, as the card is chosen. */
@Composable
private fun Modifier.shine(focused: Boolean): Modifier {
    val part = remember { Animatable(1f) }
    LaunchedEffect(focused) { if (focused && moves) { part.snapTo(0f); part.animateTo(1f, tween(700)) } }
    return drawWithContent {
        drawContent()
        if (!focused || part.value == 1f) return@drawWithContent
        val (from, to) = CardShine.band(part.value, size.width, size.height)
        drawRect(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.22f), Color.Transparent), from, to))
    }
}

/**
 * Where the Quest's pointer is on a card, eased, from -1 to 1 each way. The card is chosen by being pointed at, tips toward
 * the pointer and is lit under it. It moves only with your hand, so Reduce Motion keeps it.
 */
private class Aim(val at: MutableState<Offset>, private val easedX: State<Float>, private val easedY: State<Float>) {
    val x: Float get() = easedX.value
    val y: Float get() = easedY.value
}

@Composable
private fun rememberAim(): Aim {
    val at = remember { mutableStateOf(Offset.Zero) }
    val x = animateFloatAsState(at.value.x, spring(stiffness = 260f), label = "aimX")
    val y = animateFloatAsState(at.value.y, spring(stiffness = 260f), label = "aimY")
    return remember { Aim(at, x, y) }
}

private fun Modifier.pointedAt(aim: Aim, me: FocusRequester): Modifier = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            val e = awaitPointerEvent()
            val p = e.changes.firstOrNull()?.position ?: continue
            if (e.type == PointerEventType.Enter) runCatching { me.requestFocus() }
            aim.at.value = if (e.type == PointerEventType.Exit) Offset.Zero
                else CardTilt.aim(p.x, p.y, size.width.toFloat(), size.height.toFloat())
        }
    }
}

/** Further out than a TV's card, where depth is the point: higher, its shadow deeper. */
private fun GraphicsLayerScope.lean(aim: Aim, lift: Float, outline: Shape) {
    grow(within(1.13f), lift)
    lifted(36.dp, lift, outline)
    ambientShadowColor = Color.Black
    spotShadowColor = Color.Black
    rotationY = aim.x * CardTilt.DEGREES * lift
    rotationX = -aim.y * CardTilt.DEGREES * lift
}

/** The picture a little deeper than its frame, sliding against the tilt, under a lit glass. */
private fun Modifier.glassy(aim: Aim, lift: State<Float>): Modifier = drawWithContent {
    val up = lift.value
    if (up <= 0.01f) { drawContent(); return@drawWithContent }
    translate(-aim.x * size.width * 0.03f * up, -aim.y * size.height * 0.03f * up) { scale(1f + 0.06f * up) { this@drawWithContent.drawContent() } }
    glass(aim.x, aim.y, up)
}

/** Light where the pointer is, a glossy band sliding against the tilt, and the near edges lit. See [CardGlass]. */
private fun DrawScope.glass(aimX: Float, aimY: Float, lift: Float) {
    val (sx, sy) = CardGlass.spot(aimX, aimY)
    drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = CardGlass.SPOT * lift), Color.Transparent),
        center = Offset(sx * size.width, sy * size.height), radius = size.maxDimension * 0.9f), blendMode = BlendMode.Screen)
    val band = CardGlass.band(aimX, aimY)
    val at = Offset(band * size.width, band * size.height)
    drawRect(Brush.linearGradient(0f to Color.Transparent, 0.45f to Color.Transparent, 0.5f to Color.White.copy(alpha = CardGlass.BAND * lift),
        0.58f to Color.Transparent, 1f to Color.Transparent,
        start = at - Offset(size.width, size.height), end = at + Offset(size.width, size.height)), blendMode = BlendMode.Screen)
    val (left, top, right, bottom) = CardGlass.rims(aimX, aimY)
    val w = 2.dp.toPx()
    fun edge(lit: Float, from: Offset, over: Size) {
        if (lit > 0.01f) drawRect(Color.White.copy(alpha = lit * lift), from, over, blendMode = BlendMode.Screen)
    }
    edge(left, Offset.Zero, Size(w, size.height))
    edge(top, Offset.Zero, Size(size.width, w))
    edge(right, Offset(size.width - w, 0f), Size(w, size.height))
    edge(bottom, Offset(0f, size.height - w), Size(size.width, w))
}

/**
 * Holding OK on a remote arrives as repeated key-downs, which clickable never turns into a long click. The press is read
 * here instead: held, it opens the menu; short, it clicks on release.
 */
@Composable
private fun Modifier.heldOk(menu: () -> Unit, onClick: () -> Unit): Modifier {
    var held by remember { mutableStateOf(false) }
    return onPreviewKeyEvent { e ->
        val key = e.nativeKeyEvent
        val down = key.action == KeyEvent.ACTION_DOWN
        val up = key.action == KeyEvent.ACTION_UP
        when {
            key.keyCode == KeyEvent.KEYCODE_MENU && up -> { menu(); true }
            key.keyCode !in OK_KEYS -> false
            down -> {
                if (key.repeatCount == 0) held = false else if (!held) { held = true; menu() }
                true
            }
            up -> { if (!held) onClick(); held = false; true }
            else -> false
        }
    }
}

/** What a remote's OK arrives as. */
internal val OK_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)

/** The way the remote last moved, for the chosen card's tilt. */
object FocusDirection {
    var dx = 0f
    var dy = 0f
}
