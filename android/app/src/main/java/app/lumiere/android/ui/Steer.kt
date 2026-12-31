package app.lumiere.android.ui

import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import app.lumiere.android.Motion
import kotlinx.coroutines.flow.first

/** A page only [SteeredList] or [SteeredGrid] scrolls: the remote moving about on it does not. Its rows still turn. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SteeredPage(content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Never), content = content)

/** Where the remote comes into a row it has not been in yet: at what is marked with [wayIn], or the nearest while that is off the screen. */
class WayIn {
    internal val at = FocusRequester()
    internal var shown = 0
}

@Composable
fun Modifier.wayIn(row: WayIn): Modifier {
    DisposableEffect(row) { row.shown++; onDispose { row.shown-- } }
    return focusRequester(row.at)
}

/**
 * A row the remote comes back to where it left it, comes into by [first] or by its nearest card, and does not leave by Right:
 * Compose would go on up to the tabs. That is for the arrows: a card asked for itself is given the remote. A plain row needs
 * focusGroup after this. Compose's own focusRestorer keeps every row left, and closes the app when one of them goes.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun Modifier.entered(first: WayIn? = null): Modifier {
    val row = remember { FocusRequester() }
    return focusRequester(row).focusProperties {
        exit = { way -> row.saveFocusedChild(); if (way == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
        enter = { way ->
            when {
                way == FocusDirection.Enter -> FocusRequester.Default
                row.restoreFocusedChild() -> FocusRequester.Cancel
                first != null && first.shown > 0 -> first.at
                else -> FocusRequester.Default
            }
        }
    }
}

/** Songs in columns, that Right does not leave, as it does not a row. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.endsAtRight(): Modifier = focusProperties { exit = { if (it == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } }.focusGroup()

/** A column that is left only sideways: Up and Down stop at its ends. A page that wants the remote may still ask for it. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.leftSideways(): Modifier = focusProperties {
    exit = { if (it == FocusDirection.Up || it == FocusDirection.Down) FocusRequester.Cancel else FocusRequester.Default }
}.focusGroup()

/** As wide as the page, past the [margins] of the list it stands in: a row turns out to the page's edges, and has the margin as its own. */
fun Modifier.acrossThePage(margins: Dp = TvSpace.margin): Modifier = layout { measurable, given ->
    val margin = margins.roundToPx()
    val whole = measurable.measure(given.copy(minWidth = given.maxWidth + 2 * margin, maxWidth = given.maxWidth + 2 * margin))
    layout(given.maxWidth, whole.height) { whole.place(-margin, 0) }
}

/**
 * Puts each row the remote comes to on one line, whichever way it came: [landing] of the list's height below its top padding.
 * The screen's height would be wrong where the headset's tabs or a system bar take some of it.
 */
@Composable
fun SteeredList(list: LazyListState, focusedIndex: Int?, landing: Float = TvSpace.landing) {
    LaunchedEffect(focusedIndex) {
        val i = focusedIndex ?: return@LaunchedEffect
        // A page just come back to has no rows laid out yet, and is where it should be.
        val page = snapshotFlow { list.layoutInfo }.first { it.visibleItemsInfo.isNotEmpty() }
        val line = page.viewportSize.height * landing
        val row = page.visibleItemsInfo.firstOrNull { it.index == i }
        // Going up, the row above has usually left the screen already: fetch it first, then settle it.
        if (row == null) { list.scrollToItem(i); list.animateScrollBy(-line, tween(Motion.ms(260))) }
        else list.animateScrollBy(row.offset - line, tween(Motion.ms(260)))
    }
}

/** The same for a grid, by its lines: moving along one never scrolls. */
@Composable
fun SteeredGrid(grid: LazyGridState, focusedIndex: Int?, landing: Float = TvSpace.landing) {
    val line by remember(grid, focusedIndex) { derivedStateOf {
        val seen = grid.layoutInfo.visibleItemsInfo
        val columns = seen.count { it.row == seen.firstOrNull()?.row }.coerceAtLeast(1)
        focusedIndex?.let { i -> seen.firstOrNull { it.index == i }?.row ?: (i / columns - 1_000_000) }
    } }
    LaunchedEffect(line) {
        val i = focusedIndex ?: return@LaunchedEffect
        val at = grid.layoutInfo.viewportSize.height * landing
        val card = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.index == i }
        if (card == null) { grid.scrollToItem(i); grid.animateScrollBy(-at, tween(Motion.ms(260))) }
        else grid.animateScrollBy(card.offset.y - at, tween(Motion.ms(260)))
    }
}
