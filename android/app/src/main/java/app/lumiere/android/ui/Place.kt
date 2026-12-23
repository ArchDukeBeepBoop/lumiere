package app.lumiere.android.ui

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.currentCompositeKeyHash
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import app.lumiere.android.Screen
import kotlinx.coroutines.delay

/**
 * What a page keeps while another is open over it, so that Back finds it as it was: what it had loaded, what was chosen on
 * it, and the card the remote was on. Compose keeps where its lists were scrolled. All of it goes once the page is left.
 */
class Place {
    private val kept = mutableMapOf<String, Any>()

    /** The card or button the remote is on. */
    var onCard: Int? = null
    private var backTo: Int? = null

    /** Just come back to: the remote is going to where it was, so nothing else asks for it. */
    var returning = false
        private set

    internal val frame = FocusRequester()

    /** Whether the remote is on the page. It has to be asked: Compose tells nobody when what has the remote goes with all that is round it. */
    @OptIn(ExperimentalComposeUiApi::class)
    val held: Boolean get() = runCatching { frame.saveFocusedChild() }.getOrDefault(false)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(name: String, make: () -> T): T = kept.getOrPut(name, make) as T

    fun comeBack() { backTo = onCard; returning = backTo != null }

    /** True once, for the card or button the remote was on. */
    fun takesBack(card: Int): Boolean = (backTo == card).also { if (it) backTo = null }

    fun settled() { backTo = null; returning = false }
}

private val nowhere = Place()

val LocalPlace = staticCompositionLocalOf { nowhere }

/** What opens over a page: where the remote goes in it is not kept for the page. */
@Composable
fun OverPage(content: @Composable () -> Unit) = CompositionLocalProvider(LocalPlace provides nowhere, content = content)

/** The card or button of the page that the remote is on, or was before something opened over the page. */
object OnPage {
    var card: FocusRequester? = null

    /** Something is open over the page. As it closes, Android gives the remote to whatever comes first there: that is not where it was. */
    var covered = false

    /** The remote is there again. False when the card has gone. */
    fun back(): Boolean {
        covered = false
        return card?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
    }
}

/** Like `remember`, and still there when the page is come back to. [name] is the page's own for it. */
@Composable
fun <T : Any> kept(name: String, make: () -> T): T {
    val place = LocalPlace.current
    return remember(place, name) { place.get(name, make) }
}

/** The remote comes back to this when its page does. */
@Composable
fun Modifier.keepsPlace(me: FocusRequester = remember { FocusRequester() }): Modifier {
    val place = LocalPlace.current
    if (place === nowhere || !LocalFormFactor.current.isTv) return focusRequester(me)
    val card = currentCompositeKeyHash
    LaunchedEffect(Unit) { if (place.takesBack(card)) runCatching { me.requestFocus() } }
    return onFocusChanged { if (it.isFocused && !OnPage.covered) { place.onCard = card; OnPage.card = me } }.focusRequester(me)
}

/** The remote starts on [first], or where it was left when the page is come back to. */
@Composable
fun StartOn(first: FocusRequester, vararg whenever: Any?, after: Long = 80) {
    val place = LocalPlace.current
    LaunchedEffect(*whenever) {
        if (place.returning) return@LaunchedEffect
        delay(after)
        runCatching { first.requestFocus() }
    }
}

/** Nothing on a page takes the remote from what is open over it, however late the page has come in. */
@OptIn(ExperimentalComposeUiApi::class)
private fun Modifier.yieldsTheRemote() = focusProperties { enter = { if (OnPage.covered) FocusRequester.Cancel else FocusRequester.Default } }

/** The places of the pages now open, one for each. */
class Places(private val scrolls: SaveableStateHolder) {
    private val open = mutableMapOf<String, Place>()

    /** How many are on the screen: two while one gives way to the next. */
    var showing by mutableIntStateOf(0)
        private set

    operator fun get(page: String): Place? = open[page]

    @Composable
    fun Of(page: String, content: @Composable () -> Unit) {
        scrolls.SaveableStateProvider(page) {
            val place = remember(page) { OnPage.card = null; open.getOrPut(page) { Place() }.also { it.comeBack() } }
            // One that has gone since takes nothing back.
            LaunchedEffect(place) { delay(1_000); place.settled() }
            DisposableEffect(place) { showing++; onDispose { showing-- } }
            CompositionLocalProvider(LocalPlace provides place) { Box(Modifier.focusRequester(place.frame).yieldsTheRemote().focusGroup()) { content() } }
        }
    }

    /** Lets go of every page but [pages]. */
    fun keepOnly(pages: Set<String>) {
        (open.keys - pages).forEach { open -= it; scrolls.removeState(it) }
    }
}

/** [pages]: the names of those now open. The rest have been left. */
@Composable
fun rememberPlaces(pages: Set<String>): Places {
    val scrolls = rememberSaveableStateHolder()
    val places = remember { Places(scrolls) }
    SideEffect { places.keepOnly(pages) }
    return places
}

/** A page's name among those open. A library is known by its id: the rest of what is said of one changes. */
fun placeOf(screen: Screen, depth: Int, inRoom: Boolean): String {
    val which = when (screen) {
        is Screen.Library -> "Library ${screen.view.id}"
        is Screen.Music -> "Music ${screen.view.id}"
        is Screen.Artist -> "Artist ${screen.artist.id}"
        is Screen.LocalVideo -> "Video ${screen.files[screen.at].uri}"
        else -> screen.toString()
    }
    return "$depth $which" + if (inRoom) " in the room" else ""
}
