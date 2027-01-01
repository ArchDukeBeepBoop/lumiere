package app.lumiere.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.Prefs

// The phone's own controls: large titles, capsule buttons, rows that sink a little under a finger, and grouped lists.

/** Its sizes of type. */
object IosType {
    val largeTitle = TextStyle(fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
    val title = TextStyle(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp)
    val headline = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp)
    val body = TextStyle(fontSize = 15.sp, lineHeight = 21.sp)
    val caption = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.4.sp)
    val footnote = TextStyle(fontSize = 13.sp, lineHeight = 17.sp)
}

/** Sinks a little under the finger and springs back. It only watches: taps, long presses and scrolling still go where they went. */
fun Modifier.pressScale(): Modifier = composed {
    var down by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (down) 0.96f else 1f,
        spring(dampingRatio = 0.55f, stiffness = if (down) 1400f else 500f), label = "press")
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .pointerInput(Unit) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                down = true
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == first.id } ?: break
                    // A finger that moves is scrolling, not pressing.
                    if ((change.position - first.position).getDistance() > viewConfiguration.touchSlop) down = false
                    if (!change.pressed) break
                }
                down = false
            }
        }
}

/** Pressed, it sinks and gives a light tick, with no ripple. */
fun Modifier.iosClick(onClick: () -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    this.pressScale().clickable(remember { MutableInteractionSource() }, indication = null) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
    }
}

/** [iosClick], and [hold] on a long press. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.iosHold(hold: () -> Unit, onClick: () -> Unit): Modifier = composed {
    val haptic = LocalHapticFeedback.current
    this.pressScale().combinedClickable(remember { MutableInteractionSource() }, indication = null, onLongClickLabel = "Options", onLongClick = hold) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); onClick()
    }
}

/** [LButton] with an icon and a name. */
@Composable
fun IosButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = true) =
    LButton(onClick, modifier.height(48.dp), primary) {
        icon?.let { Icon(it, null, Modifier.size(20.dp)); Spacer(Modifier.width(6.dp)) }
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

/** A frosted circle with an icon: "+", "…", the remote, the back chevron over artwork. */
@Composable
fun IosCircle(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Int = 44, tint: Color = Color.White) {
    Box(modifier.size(size.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).iosClick(onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, tint = tint, modifier = Modifier.size((size * 0.5f).dp))
    }
}

/** A row's title, with a chevron when it opens the whole row. */
@Composable
fun IosSectionHeader(title: String, onMore: (() -> Unit)? = null, margin: Dp = LocalFormFactor.current.gutter) {
    Row(Modifier.fillMaxWidth().then(if (onMore != null) Modifier.clickable(remember { MutableInteractionSource() }, null, onClick = onMore) else Modifier)
        .padding(horizontal = margin), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = IosType.title, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        if (onMore != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "See all", tint = Palette.textSecondary, modifier = Modifier.size(26.dp))
    }
}

/** Small capitals above a card's name: RESUME, NEXT EPISODE, UP NEXT. */
@Composable
fun IosCaption(text: String, modifier: Modifier = Modifier, color: Color = Palette.textSecondary) {
    Text(text.uppercase(), style = IosType.caption, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier)
}

/** A phone page's own name, with its buttons on the right. [margin] is 0 in a list that has one. As tall with buttons as without, so every page's stands at one height. */
@Composable
fun IosLargeTitle(title: String, margin: Dp = 16.dp, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = margin, end = margin, top = 8.dp, bottom = 6.dp).heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = IosType.largeTitle, color = Palette.textPrimary, modifier = Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
    }
}

/** The bar over the top of a page as it scrolls: clear at [shown] 0, and near black with the page's name at 1. */
@Composable
fun IosTopBar(shown: Float, title: String, underStatusBar: Boolean = true,
              leading: @Composable RowScope.() -> Unit = {}, trailing: @Composable RowScope.() -> Unit = {}) {
    Box(Modifier.fillMaxWidth().background(Palette.canvas.copy(alpha = shown))) {
        Row(Modifier.fillMaxWidth().then(if (underStatusBar) Modifier.statusBarsPadding() else Modifier).height(if (underStatusBar) 52.dp else 44.dp)
            .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, content = leading)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically, content = trailing)
        }
        Text(title, style = IosType.headline, color = Palette.textPrimary.copy(alpha = shown), maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = if (underStatusBar) 15.dp else 12.dp, start = 96.dp, end = 96.dp))
        if (shown > 0.5f) HorizontalDivider(Modifier.align(Alignment.BottomCenter), 0.5.dp, Color.White.copy(alpha = 0.12f * shown))
    }
}

/** How far the bar over a page has come in, as the foot of the [picture] at its top goes under it. */
@Composable
fun barShown(list: LazyListState, picture: Dp): State<Float> {
    val height = with(LocalDensity.current) { picture.toPx() }
    return remember(list, height) { derivedStateOf {
        if (list.firstVisibleItemIndex > 0) 1f else ((list.firstVisibleItemScrollOffset - height * 0.55f) / (height * 0.25f)).coerceIn(0f, 1f)
    } }
}

/** One row of a grouped list: a mark, a name, a line under it, a value, a chevron. */
class IosRow(val title: String, val icon: ImageVector, val value: String? = null, val note: String? = null, val onClick: () -> Unit)

/** Rows in one rounded group, with hairlines between them. */
@Composable
fun IosGroup(rows: List<IosRow>, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surface)) {
        rows.forEachIndexed { i, r ->
            Row(Modifier.fillMaxWidth().clickable(onClick = r.onClick).padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(r.icon, null, tint = Palette.textPrimary, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.title, style = IosType.body, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    r.note?.let { Text(it, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                }
                r.value?.let { Text(it, Modifier.padding(start = 10.dp), style = IosType.footnote, color = Palette.textSecondary, maxLines = 1) }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = Palette.textMuted, modifier = Modifier.size(22.dp))
            }
            if (i < rows.lastIndex) HorizontalDivider(Modifier.padding(start = 56.dp), 0.5.dp, Palette.border)
        }
    }
}

@Composable
fun IosChip(selected: Boolean, label: String, onClick: () -> Unit) = LChip(selected, onClick, { Text(label, maxLines = 1) })

/** Where a search is typed, with a cross that clears it. [idle] stands in the cross's place while nothing is typed. */
@Composable
fun IosSearchField(value: String, onChange: (String) -> Unit, placeholder: String, margin: Dp = 16.dp, idle: @Composable () -> Unit = {}) {
    val focus = LocalFocusManager.current
    Row(Modifier.fillMaxWidth().padding(horizontal = margin, vertical = 4.dp).height(40.dp).clip(RoundedCornerShape(10.dp)).background(Palette.surface)
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Default.Search, null, Modifier.size(20.dp), Palette.textSecondary)
        Box(Modifier.weight(1f).padding(start = 6.dp)) {
            if (value.isEmpty()) Text(placeholder, style = IosType.body, color = Palette.textMuted, maxLines = 1)
            BasicTextField(value, onChange, Modifier.fillMaxWidth(), singleLine = true, textStyle = IosType.body.copy(color = Palette.textPrimary),
                cursorBrush = SolidColor(Palette.accent), keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }))
        }
        if (value.isNotEmpty()) Icon(Icons.Default.Cancel, "Clear", Modifier.size(20.dp).clickable { onChange("") }, Palette.textMuted) else idle()
    }
}

/** The page's name at the top once its [IosLargeTitle] has scrolled away. */
@Composable
fun IosCollapsedTitle(list: LazyListState, title: String) {
    val shown by remember { derivedStateOf {
        if (list.firstVisibleItemIndex > 0) 1f else (list.firstVisibleItemScrollOffset / 90f).coerceIn(0f, 1f)
    } }
    if (shown > 0f) IosTopBar(shown, title, underStatusBar = false)
}

/** How many posters go across: as chosen, or more on a phone on its side. */
@Composable
fun phoneColumns(): Int {
    val w = LocalConfiguration.current.screenWidthDp
    val chosen = Prefs.of(LocalContext.current).phonePosters
    return if (w < 600) chosen else (w / 150).coerceAtLeast(4) + chosen - 3
}

/** The height of a picture as wide as the page: [ratio] of the width, but never more than most of a wide window. */
@Composable
fun heroHeight(ratio: Float): Dp {
    val c = LocalConfiguration.current
    return minOf(c.screenWidthDp / ratio, c.screenHeightDp * 0.78f).dp
}

/** A few choices side by side in one track, the chosen one raised. */
@Composable
fun IosSegmented(options: List<String>, selected: Int, onPick: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(34.dp).clip(RoundedCornerShape(9.dp)).background(Palette.surface).padding(2.dp)) {
        options.forEachIndexed { i, o ->
            Box(Modifier.weight(1f).fillMaxWidth().height(30.dp).clip(RoundedCornerShape(7.dp))
                .background(if (i == selected) Palette.chosen else Color.Transparent)
                .clickable(remember { MutableInteractionSource() }, null) { onPick(i) }, contentAlignment = Alignment.Center) {
                Text(o, style = IosType.footnote.copy(fontWeight = FontWeight.SemiBold), color = Palette.textPrimary, maxLines = 1)
            }
        }
    }
}

/** A grey button with its words in the accent: Play, Shuffle. */
@Composable
fun IosTintedButton(text: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.height(46.dp).clip(RoundedCornerShape(12.dp)).background(Palette.surface).iosClick(onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Palette.accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, style = IosType.headline, color = Palette.accent)
    }
}
