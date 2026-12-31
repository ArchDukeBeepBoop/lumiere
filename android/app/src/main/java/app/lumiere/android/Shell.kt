package app.lumiere.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import app.lumiere.android.music.MiniPlayer
import app.lumiere.android.tv.SongBar
import app.lumiere.android.tv.TvMenu
import app.lumiere.android.tv.rightGoesToSong
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.MaterialYou
import app.lumiere.android.ui.OnPage
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Places
import app.lumiere.android.ui.QuestTabBar
import app.lumiere.android.ui.placeOf
import app.lumiere.android.ui.questGround
import app.lumiere.android.ui.rememberPlaces
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The frame round every page: the phone's tabs along its foot, the TV's menu at its side, the headset's bar above, and one page
 * giving way to the next. The players fill the screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Shell(state: AppState, page: @Composable (Screen) -> Unit) {
    val tv = LocalFormFactor.current.isTv
    val top = state.top
    val fullScreen = top.fillsTheScreen
    val tabs = tabs(state, tv)
    val context = LocalContext.current
    LaunchedEffect(state.settings.wallpaperColours) { MaterialYou.follow(context, state.settings.wallpaperColours) }
    val names = state.stack.mapIndexed { i, screen -> placeOf(screen, i + 1, state.roomOpen) }
    val places = rememberPlaces(names.toSet())
    var onTabs by remember { mutableStateOf(false) }
    // The song's bar is the TV's: the headset has it among its tabs, and the phone has its own.
    val songBar = tv && !Flavor.quest && !fullScreen
    if (tv) KeepsRemote(state, places, names.last()) { onTabs || SongBar.on }
    val room = when {
        fullScreen -> Modifier
        tv -> Modifier.systemBarsPadding().imePadding()
        // Each of the phone's pages keeps clear of the status bar itself, or draws its picture under it.
        else -> Modifier.navigationBarsPadding().imePadding()
    }
    // The phone's keyboard stands where the tabs and the song playing were, and what is typed needs the room.
    val typing = WindowInsets.isImeVisible
    Column(Modifier.fillMaxSize().then(if (Flavor.quest && tv) Modifier.questGround() else Modifier.background(Palette.ground)).then(room)) {
        if (Flavor.quest && tv && !fullScreen) QuestTabBar(state, tabs, top, Modifier.align(Alignment.CenterHorizontally).onFocusChanged { onTabs = it.hasFocus })
        Box(Modifier.weight(1f).then(if (songBar) Modifier.rightGoesToSong() else Modifier)) {
            Pages(state, places, names, tabs, tv, page)
            if (!fullScreen) OverPages(state, tabs, tv, typing)
        }
        if (songBar) SongBar(state)
        if (!tv && !fullScreen && !typing) PhoneTabBar(tabs, state)
    }
}

@Composable
private fun OverPages(state: AppState, tabs: List<Tab>, tv: Boolean, typing: Boolean) {
    if (!tv && !typing) MiniPlayer(state)
    if (tv && !Flavor.quest) AnimatedVisibility(state.tvMenuOpen, enter = slideInHorizontally { -it } + fadeIn(tween(150)),
        exit = slideOutHorizontally { -it } + fadeOut(tween(120))) { TvMenu(state, tabs) }
}

/**
 * What had the remote has gone, a menu, a card or the whole page before this one: it goes back to where it was on the page
 * called [name], else to the first thing down it. The headset's tabs may have it too ([onTabs]).
 */
@Composable
private fun KeepsRemote(state: AppState, places: Places, name: String, onTabs: () -> Boolean) {
    val focus = LocalFocusManager.current
    // What opens over the page holds the remote itself, and may be without it for a moment as what it lists changes.
    val covered = state.quickToggles || state.tvMenuOpen || state.confirmExit || state.question != null ||
        state.actionsFor != null || state.filtering != null || state.pinFor != null || state.choosingPin
    SideEffect { if (covered) OnPage.covered = true }
    LaunchedEffect(covered) { if (!covered) OnPage.back() }
    LaunchedEffect(state.hasRemote, name, covered) {
        if (covered || state.top is Screen.Player) return@LaunchedEffect
        // The page before it has the remote until it is gone.
        snapshotFlow { places.showing }.first { it == 1 }
        fun held() = onTabs() || places[name]?.held == true
        repeat(3) { delay(120); if (held() || OnPage.back()) return@LaunchedEffect }
        // There may be nothing to go to yet: the page is still waiting for the Mac.
        while (!held() && !SongBar.passedOver { focus.moveFocus(FocusDirection.Down) }) delay(300)
    }
}

/** A page of the stack, by its [name] among those open; [tab]: the one it was opened from. */
private class Shown(val screen: Screen, val name: String, val depth: Int, val tab: Screen?)

/** The page on top. The ones under it keep their places. */
@Composable
private fun Pages(state: AppState, places: Places, names: List<String>, tabs: List<Tab>, tv: Boolean, page: @Composable (Screen) -> Unit) {
    val top = state.top
    // Never the player: its picture stays black on some TVs when it is drawn through an animation.
    if (top is Screen.Player) { page(top); return }
    AnimatedContent(Shown(top, names.last(), names.size, state.stack.getOrNull(1)), transitionSpec = { change(tabs, tv) }, contentKey = { it.name }, label = "pages") { shown ->
        places.Of(shown.name) {
            // Home and a title's page draw their pictures under the phone's status bar.
            val under = tv || shown.screen == Screen.NowPlaying || shown.screen == Screen.Home || shown.screen is Screen.Detail
            Box(if (under) Modifier else Modifier.statusBarsPadding()) { page(shown.screen) }
        }
    }
}

private val push = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)

private fun AnimatedContentTransitionScope<Shown>.change(tabs: List<Tab>, tv: Boolean): ContentTransform {
    fun at(page: Shown) = tabs.indexOfFirst { it.owns(page.tab ?: Screen.Home) }
    val otherTab = targetState.tab != initialState.tab && targetState.depth <= 2 && initialState.depth <= 2
    return when {
        Motion.reduced -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
        // From tab to tab the phone's pages change places, and a TV's ease a short way toward the one chosen.
        otherTab && !tv -> fadeIn(tween(140)) togetherWith fadeOut(tween(90))
        otherTab -> {
            val way = if (at(targetState) >= at(initialState)) 1 else -1
            (slideInHorizontally(tween(260)) { way * it / 14 } + fadeIn(tween(220))) togetherWith (slideOutHorizontally(tween(200)) { -way * it / 14 } + fadeOut(tween(150)))
        }
        // A whole page sliding costs a small box frames it hasn't got.
        tv -> fadeIn(tween(120)) togetherWith fadeOut(tween(90))
        // Deeper, the new page slides over the last, which moves a third aside and dims. Back is the other way round.
        targetState.depth >= initialState.depth -> slideInHorizontally(tween(340, easing = push)) { it }
            .togetherWith(slideOutHorizontally(tween(340, easing = push)) { -it / 3 } + fadeOut(tween(340), 0.5f)).apply { targetContentZIndex = 1f }
        else -> (slideInHorizontally(tween(320, easing = push)) { -it / 3 } + fadeIn(tween(320), 0.5f))
            .togetherWith(slideOutHorizontally(tween(320, easing = push)) { it }).apply { targetContentZIndex = -1f }
    }
}
