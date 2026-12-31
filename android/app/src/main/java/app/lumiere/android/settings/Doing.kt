package app.lumiere.android.settings

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.BuildConfig
import app.lumiere.android.Diagnostics
import app.lumiere.android.PrefNames
import app.lumiere.android.Prefs
import app.lumiere.android.Screen
import app.lumiere.android.Updater
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.ServerError
import app.lumiere.android.api.changePassword
import app.lumiere.android.api.inWords
import app.lumiere.android.api.tryTo
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.downloads.KeptShows
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LField
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.SwitchRow
import app.lumiere.android.ui.sizeInWords
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// What the rows of Settings do, and those drawn by hand.

/** Looks for a newer version on the Mac, or installs the one that is there. The row itself says how it is going. */
internal fun AppState.updateItself() {
    val mac = server ?: return Notice.failed("Not connected to the Mac.")
    if (Updater.busy) return
    scope.launch { if (Updater.ready != null) Updater.install(app, mac) else Updater.check(mac) }
}

internal fun AppState.sendDiagnostics() = act {
    val mac = server ?: return@act
    if (Diagnostics.send(mac)) Notice.show("Sent to the Mac") else Notice.failed("Couldn't reach the Mac.")
}

@Composable
internal fun spaceTaken(state: AppState): String {
    val count = state.downloads.all.size
    val said by produceState("", count) {
        value = withContext(Dispatchers.IO) {
            "${sizeInWords(state.app.filesDir.usableSpace)} free. Downloads use ${sizeInWords(state.downloads.usedBytes())}."
        }
    }
    return said
}

/** The shows kept on this device that this room may name. */
@Composable
internal fun ShowsKept(state: AppState) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val shows = KeptShows.of(state.app).shows.filter { !state.hides(it.library) }
    if (shows.isEmpty()) Text("None yet.", style = MaterialTheme.typography.bodyMedium)
    shows.forEach { show ->
        val item = Item(id = show.id, name = show.name, type = "Series", libraryId = show.library)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(show.name, style = MaterialTheme.typography.bodyLarge)
                Text("The next ${show.count} episodes", style = MaterialTheme.typography.labelMedium)
            }
            LButton({ state.push(Screen.SavedShow(item)) }, primary = false) { Text("Change") }
        }
    }
}

@Composable
internal fun AboutDevice(state: AppState) {
    val said by produceState("") { value = withContext(Dispatchers.IO) { about(state.app, state.session?.serverUrl) } }
    Text(said, style = MaterialTheme.typography.bodyMedium)
}

private fun about(context: Context, mac: String?): String {
    val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
    val here = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.firstOrNull { !it.isLoopbackAddress && it is Inet4Address }?.hostAddress
    }.getOrNull()
    return listOf(
        "Lumiere ${BuildConfig.VERSION_NAME}",
        "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
        "Memory: ${sizeInWords(memory.availMem)} free of ${sizeInWords(memory.totalMem)}",
        "Storage: ${sizeInWords(context.filesDir.usableSpace)} free of ${sizeInWords(context.filesDir.totalSpace)}",
        "This device: ${here ?: "no network"}",
        "The Mac: ${mac ?: "not signed in"}",
    ).joinToString("\n")
}

@Composable
internal fun SignedIn(state: AppState) {
    state.session?.let { Text("${it.userName} on ${it.serverName}\n${it.serverUrl}", style = MaterialTheme.typography.bodyMedium) }
}

/** The preferences set differently from how Lumiere comes, and a way back for each. */
@Composable
internal fun YourChanges(p: Prefs) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val changes = p.changes()
    if (changes.isEmpty()) Text("Everything is as Lumiere comes.", style = MaterialTheme.typography.bodyMedium)
    changes.forEach { (key, now, was) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(PrefNames.of(key), style = MaterialTheme.typography.bodyLarge)
                Text("$now, was $was", style = MaterialTheme.typography.labelMedium)
            }
            LButton({ p.reset(key) }, primary = false) { Text("Reset") }
        }
    }
}

/** Which libraries are private: the Mac's, or this device's own to choose. */
@Composable
internal fun PrivateLibraries(state: AppState) {
    val p = state.settings
    val libraries = state.views.filter { it.collectionType != "boxsets" && it.collectionType != "playlists" }
    when {
        libraries.isEmpty() -> Text("Open Home once to list the libraries.", style = MaterialTheme.typography.bodyMedium)
        p.privateFollowsMac -> Text(libraries.filter { it.id in state.macPrivate }.joinToString(", ") { it.name }.ifEmpty { "The Mac has none." },
            style = MaterialTheme.typography.bodyMedium)
        else -> Column { libraries.forEach { library ->
            SwitchRow(library.name, null, library.id in p.privateLibraries) { on ->
                p.privateLibraries = if (on) p.privateLibraries + library.id else p.privateLibraries - library.id
                state.changes++
            }
        } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DevicePin(state: AppState) {
    val set = state.settings.devicePin.isNotEmpty()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        LButton({ state.choosingPin = true }, primary = false) { Text(if (set) "Change PIN" else "Set a PIN") }
        if (set) LButton({ state.settings.devicePin = "" }, primary = false) { Text("Remove PIN") }
    }
}

@Composable
internal fun ChangePassword(state: AppState) {
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        LField(current, { current = it }, label = "Current password", keys = KeyboardType.Password)
        LField(new, { new = it }, label = "New password, 8 characters or more", keys = KeyboardType.Password)
        LButton({ scope.launch {
            val mac = state.server ?: return@launch
            note = tryTo { mac.changePassword(current, new) }.fold({ current = ""; new = ""; "Changed." },
                { if (it is ServerError && it.code == 403) "The current password is wrong." else it.inWords() })
        } }, enabled = current.isNotEmpty() && new.length >= 8) { Text("Change Password") }
        note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}
