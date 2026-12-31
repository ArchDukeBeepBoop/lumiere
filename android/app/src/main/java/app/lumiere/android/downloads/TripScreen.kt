package app.lumiere.android.downloads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.act
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.inWords
import app.lumiere.android.api.minutesInWords
import app.lumiere.android.api.pack
import app.lumiere.android.api.tryTo
import app.lumiere.android.enough
import app.lumiere.android.player.Compatibility
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LChip
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.StartOn
import app.lumiere.android.ui.Unanswered
import app.lumiere.android.ui.WhileSeen
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.kept
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A trip being packed: how long, what from, and what the Mac answered. */
internal class Packing(private val state: AppState) {
    var hours by mutableIntStateOf(4)
    var from by mutableStateOf(TripFrom.entries.toSet())
        private set
    var trip by mutableStateOf<Trip?>(null)
    var problem by mutableStateOf<String?>(null)
        private set
    var asks by mutableIntStateOf(0)

    /** Never the last one: there would be nothing to choose from. */
    fun toggle(one: TripFrom) { (if (one in from) from - one else from + one).takeIf { it.isNotEmpty() }?.let { from = it } }

    private fun here() = state.shownDownloads().map { Here(it, state.ledger.apply(it.item, trustServer = false), null) }

    private var asked: List<Any>? = null

    suspend fun ask() {
        val now = listOf(hours, from, asks)
        // Come back to: what was taken out stays out.
        if (now == asked && trip != null) return
        asked = now
        trip = null
        problem = null
        val here = minutesOf(here().map { it.ticksLeft })
        val wanted = Trip(hours * 60L, here, emptyList())
        if (wanted.short == 0L) { trip = wanted; return }
        tryTo { choose(wanted) }.onSuccess { trip = wanted.with(it) }.onFailure {
            problem = if ((it as? ServerError)?.code == 404) "The Mac needs a newer Lumiere for this." else it.inWords()
        }
    }

    /** More for the time that taking something out has left empty. */
    suspend fun fill() {
        val now = trip ?: return
        val more = choose(now)
        trip = now.with(more)
        if (more.isEmpty()) Notice.show("There's nothing more that fits")
    }

    private suspend fun choose(trip: Trip) = withContext(Dispatchers.IO) { (state.downloads.room(state.settings.downloadCapGb) - trip.bytes) to Compatibility.undecodable }.let { (room, skip) ->
        val mac = state.server
        if (mac == null || room <= 0) return@let emptyList()
        val had = here().map { it.id } + trip.titles.map { it.item.id }
        mac.pack(trip.short, room, from.map { it.key }, skip, trip.left, had, state.roomOpen).filter { !state.hides(it.item.libraryId) }
    }
}

/** Enough to watch for the time you'll be away, chosen by Lumiere and corrected by you. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TripScreen(state: AppState) {
    val packing = kept("trip") { Packing(state) }
    val first = remember { FocusRequester() }
    StartOn(first)
    // Kept while its page is away, unless something else was asked for meanwhile.
    WhileSeen(packing.hours, packing.from, packing.asks) { packing.ask() }
    val trip = packing.trip
    DownloadsPage("Pack for a Trip") {
        item { Heading("How much do you want to watch?") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Trip.HOURS.forEachIndexed { i, hours -> Box(if (i == 0) Modifier.focusRequester(first) else Modifier) { LChip(packing.hours == hours, { packing.hours = hours }) { Text("$hours hours") } } }
            }
        }
        item { Heading("What from?") }
        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TripFrom.entries.forEach { one -> LChip(one in packing.from, { packing.toggle(one) }) { Text(one.title) } }
            }
        }
        when {
            trip == null -> item { packing.problem?.let { Unanswered(it) { packing.asks++ } } ?: Said("Choosing…", Modifier.padding(top = 18.dp)) }
            trip.titles.isEmpty() -> item { Said(if (trip.short == 0L) "There's enough here for that already." else "Nothing was found that fits. Make some room, or choose from more.", Modifier.padding(top = 18.dp)) }
            else -> {
                item { Heading(trip.about) }
                if (trip.here > 0) item { Said("With ${minutesInWords(trip.here)} that is here already.") }
                item { Take(state, packing, trip) }
                items(trip.batches, { it.id }) { batch -> BatchRow(state, batch, batch.id !in trip.left) { packing.trip = trip.taking(batch.id, batch.id in trip.left) } }
            }
        }
    }
}

@Composable
private fun Take(state: AppState, packing: Packing, trip: Trip) = Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    val going = trip.going.flatMap { batch -> batch.items.map { it.id } }
    LButton({ state.pop(); state.act { state.save(going, "title") } }, enabled = going.isNotEmpty()) { Text("Download ${counted(going.size, "Title")}") }
    // Only once something has been taken out: until then the Mac has given what there is.
    if (trip.left.isNotEmpty() && trip.short > 0) LButton({ state.act { packing.fill() } }, primary = false) { Text("Fill ${minutesInWords(trip.short)}") }
}
