package app.lumiere.android.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** What a TV page does as the remote moves down it. */
enum class Follow {
    /** What is chosen goes near the top, at one height whichever way the remote came. */
    Line,
    /** It moves only as far as it takes to show what is chosen and what comes after. For lists of lines. */
    Reach,
    /** It stays: something else moves it. See [SteeredList]. */
    Never,
}

/**
 * How a TV page follows the remote: down it, as [down] says. Along a row, the chosen card stands at the page's margin and the
 * row slides under it. A spec is told sizes and not which way, so a list as wide as the screen is taken for a row.
 * [before]: what stands before each card of a row, and is to be seen with it.
 */
@OptIn(ExperimentalFoundationApi::class)
class TvScroll(private val screenWidth: Float, private val screenHeight: Float, private val down: Follow, private val before: Float = 0f) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
        containerSize > screenHeight * 1.2f && containerSize >= screenWidth * 0.7f -> offset - containerSize * MARGIN - before
        down == Follow.Never -> 0f
        // So does any short list: a menu, Settings.
        down == Follow.Reach || containerSize < screenHeight * 0.75f -> reach(offset, size, containerSize)
        else -> offset - containerSize * 0.1f
    }

    /** The next line shows as well, so that a list never seems to end where it does not. */
    private fun reach(offset: Float, size: Float, shown: Float): Float {
        val next = size.coerceAtMost((shown - size) / 2)
        return when {
            next < 0f -> offset
            offset < next -> offset - next
            else -> (offset + size + next - shown).coerceAtLeast(0f)
        }
    }

    private companion object {
        /** [TvSpace.margin] of a TV's width. */
        const val MARGIN = 0.058f
    }
}

@Composable
fun rememberTvScroll(down: Follow = Follow.Line, before: Dp = 0.dp): TvScroll {
    val screen = LocalConfiguration.current
    val density = LocalDensity.current.density
    return remember(screen.screenWidthDp, screen.screenHeightDp, density, down, before) {
        TvScroll(screen.screenWidthDp * density, screen.screenHeightDp * density, down, before.value * density)
    }
}

/** A Top 10 on a TV: its row stops where a card's number shows with it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Numbered(numbered: Boolean = true, row: @Composable () -> Unit) =
    if (numbered) CompositionLocalProvider(LocalBringIntoViewSpec provides rememberTvScroll(Follow.Never, 58.dp), content = row) else row()
