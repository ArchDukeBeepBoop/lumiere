package app.lumiere.android.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lumiere.android.ui.OnPage
import app.lumiere.android.ui.OverPage
import app.lumiere.android.ui.TvPill
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.frosted
import app.lumiere.android.ui.holdsRemote
import kotlinx.coroutines.delay

/** A choice over the page, in a list at the right with a tick beside the [current] one. [allLabel] heads it, for no choice. */
@Composable
internal fun TvChooser(title: String, options: List<String>, current: String?, allLabel: String? = "All", onPick: (String?) -> Unit, onClose: () -> Unit) = OverPage {
    val all = listOfNotNull(allLabel?.let { null to it }) + options.map { it to it }
    // Opened on the current one, however far down the list: a row off screen can't take the remote.
    val now = all.indexOfFirst { it.first == current }.coerceAtLeast(0)
    val list = rememberLazyListState(now)
    val here = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { here.requestFocus() } }
    var done by remember { mutableStateOf(false) }
    /** What asked has the remote before this goes: gone with it, Android would give it to the first thing on the page. */
    fun close(pick: () -> Unit) { done = true; OnPage.back(); pick(); onClose() }
    BackHandler { close { } }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)), Alignment.CenterEnd) {
        Column(Modifier.holdsRemote { done }.padding(end = 36.dp).width(340.dp).heightIn(max = 480.dp).frosted(22).padding(10.dp)) {
            Text(title, Modifier.padding(start = 14.dp, top = 6.dp, bottom = 8.dp), style = TvType.meta)
            LazyColumn(state = list, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(all) { i, (value, label) ->
                    TvPill({ close { onPick(value) } }, Modifier.fillMaxWidth().then(if (i == now) Modifier.focusRequester(here) else Modifier), shape = RoundedCornerShape(12.dp)) {
                        Box(Modifier.size(22.dp)) { if (value == current) Icon(Icons.Default.Check, null, Modifier.size(20.dp)) }
                        Spacer(Modifier.width(8.dp))
                        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
        }
    }
}
