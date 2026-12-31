package app.lumiere.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tryTo
import kotlinx.coroutines.CoroutineScope

/**
 * What a page asked the Mac for. No answer is not an empty one: [value] keeps what it had, and [problem] says why there is
 * nothing where nothing has ever come.
 */
@Stable
class Answer<T : Any>(internal var load: suspend () -> T) {
    var value by mutableStateOf<T?>(null)
    var problem by mutableStateOf<String?>(null)
        private set
    /** The last time it was asked, nothing came: what [value] holds is from before. */
    var missed by mutableStateOf(false)
        private set
    /** How often it has been asked again by hand. */
    var asks by mutableIntStateOf(0)
        private set

    suspend fun ask() {
        tryTo { load() }.onSuccess { value = it; problem = null; missed = false }.onFailure { missed = true; if (value == null) problem = it.inWords() }
    }

    fun again() { problem = null; asks++ }
}

/**
 * [work] now, and again whenever the app is come back to: a TV can be left on one page overnight. Stopped while nobody sees the
 * page. Once more for each change of [whenever].
 */
@Composable
fun WhileSeen(vararg whenever: Any?, work: suspend CoroutineScope.() -> Unit) {
    val window = LocalLifecycleOwner.current
    LaunchedEffect(*whenever) { window.repeatOnLifecycle(Lifecycle.State.STARTED, work) }
}

/** What the person has changed since the app opened, counted. Whatever the page shows is asked for again after each. */
val LocalChanges = compositionLocalOf { 0 }

/**
 * Asked for as the page opens, and again on every return to it, after each change made by hand and whenever [whenever] changes.
 * [name] is the page's own for it.
 */
@Composable
fun <T : Any> answer(name: String, vararg whenever: Any?, load: suspend () -> T): Answer<T> {
    val answer = kept(name) { Answer(load) }
    answer.load = load
    WhileSeen(answer, answer.asks, LocalChanges.current, *whenever) { answer.ask() }
    return answer
}

/** A page with nothing on it yet. */
@Composable
fun NothingHere(words: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 72.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
        Icon(Icons.Outlined.Inbox, null, Modifier.size(64.dp), Palette.textMuted)
        Text(words, style = MaterialTheme.typography.titleMedium, color = Palette.textSecondary, textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 520.dp))
    }
}

/** Why a page has nothing on it, and a way to ask again. */
@Composable
fun Unanswered(problem: String, modifier: Modifier = Modifier, again: () -> Unit) {
    Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 520.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(problem, style = MaterialTheme.typography.titleMedium, color = Palette.textSecondary, textAlign = TextAlign.Center)
            LButton(onClick = again) { Text("Try Again") }
        }
    }
}
