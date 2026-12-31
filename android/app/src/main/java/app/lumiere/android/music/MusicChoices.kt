package app.lumiere.android.music

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvSpace
import kotlinx.coroutines.launch

/** One choice from a list, opened over the page. [none] heads the list, for no choice. */
internal class Choosing(val title: String, val options: List<String>, val now: String?, val none: String? = "All", val pick: (String?) -> Unit)

/** The years a library may have music of, by decade. */
internal val DECADES: List<Int> = (2020 downTo 1950 step 10).toList()

/** What stands over a list of music: how it is sorted, with whatever else [first] holds, then what it is narrowed to. A pill in use is lit. */
@Composable
internal fun Choices(shelves: MusicShelves, choice: MusicChoice, songs: Boolean, ask: (Choosing) -> Unit, modifier: Modifier, onChoice: (MusicChoice) -> Unit,
                     first: @Composable RowScope.() -> Unit) {
    val genres = shelves.genres
    LaunchedEffect(genres) { if (genres.asked == 0) genres.more() }
    // The words stand on the page's margin, and a pill round them reaches past it.
    val side = if (songs) TvSpace.margin else 0.dp
    Row(modifier.offset(x = side - 18.dp).padding(top = 4.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        first()
        Choice("Favourites", choice.starred) { onChoice(choice.copy(starred = !choice.starred)) }
        if (songs) Choice("Not Played", choice.unheard) { onChoice(choice.copy(unheard = !choice.unheard)) }
        if (genres.rows.isNotEmpty()) Choice(choice.genre ?: "Genre", choice.genre != null) {
            ask(Choosing("Genre", genres.rows.map { it.name }, choice.genre) { onChoice(choice.copy(genre = it)) })
        }
        Choice(choice.decade?.let { "${it}s" } ?: "Decade", choice.decade != null) {
            ask(Choosing("Decade", DECADES.map { "${it}s" }, choice.decade?.let { "${it}s" }) { onChoice(choice.copy(decade = it?.dropLast(1)?.toInt())) })
        }
        if (!choice.plain) Choice("Clear") { onChoice(MusicChoice()) }
    }
}

@Composable
internal fun Choice(label: String, on: Boolean = false, press: () -> Unit) = TvPill(press, selected = on) { Text(label, maxLines = 1) }

/** Back, down a long page, goes to its top and to [tabs] first. From there it leaves the page. */
@Composable
internal fun BackToTop(tabs: FocusRequester, down: () -> Boolean, climb: suspend () -> Unit) {
    val scope = rememberCoroutineScope()
    val isDown by remember { derivedStateOf(down) }
    BackHandler(isDown) {
        // The remote first: the card it is on goes as the page jumps.
        runCatching { tabs.requestFocus() }
        scope.launch { climb() }
    }
}

/** Left, where nothing more is to the left, opens the TV's menu, as it does on Home. */
@Composable
internal fun Modifier.leftOpensMenu(state: AppState): Modifier {
    if (Flavor.quest) return this
    val focus = LocalFocusManager.current
    return onKeyEvent { e ->
        val key = e.nativeKeyEvent
        if (key.keyCode != KeyEvent.KEYCODE_DPAD_LEFT || key.action != KeyEvent.ACTION_DOWN) return@onKeyEvent false
        if (!focus.moveFocus(FocusDirection.Left) && key.repeatCount == 0) state.tvMenuOpen = true
        true
    }
}
