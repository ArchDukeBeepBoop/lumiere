package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.act
import app.lumiere.android.api.FolderEntry
import app.lumiere.android.api.LibraryKind
import app.lumiere.android.api.Server
import app.lumiere.android.api.ServerLibrary
import app.lumiere.android.api.addLibraryFolder
import app.lumiere.android.api.browse
import app.lumiere.android.api.createLibrary
import app.lumiere.android.api.inWords
import app.lumiere.android.api.libraries
import app.lumiere.android.api.removeLibrary
import app.lumiere.android.api.removeLibraryFolder
import app.lumiere.android.api.tryTo
import app.lumiere.android.setPrivate
import kotlinx.coroutines.launch

/** The libraries on the server. The setup guide's pages and Settings share the one answer. */
@Composable
internal fun serverLibraries(server: Server): Answer<List<ServerLibrary>> = answer("libraries") { server.libraries() }

/** The server's libraries and the folders that fill them: in the setup guide, and in Settings › Your Setup. */
@Composable
fun LibrariesEditor(state: AppState, showsRoom: Boolean = true) {
    val server = state.server ?: return
    val libraries = serverLibraries(server)
    var adding by remember { mutableStateOf(false) }
    /** Goes up when the remote is left on nothing: a library has gone, or the form has closed. */
    var turn by remember { mutableIntStateOf(0) }

    fun change(work: suspend () -> Unit) = state.act {
        val done = tryTo { work() }
        libraries.ask()
        state.followLibrary()
        done.getOrThrow()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        libraries.problem?.let { Unanswered(it, again = libraries::again) }
        if (libraries.value?.isEmpty() == true && !adding) {
            Text("No libraries yet. Add one and choose the folders that hold your films, shows or music. Nothing in them is moved or changed.",
                style = MaterialTheme.typography.bodyMedium)
        }
        libraries.value.orEmpty().forEach { library ->
            key(library.id) {
                LibraryCard(state, server, library, showsRoom, onRemove = { turn++; change { server.removeLibrary(library.id) } }, ::change)
            }
        }
        if (adding) AddLibrary(server) { added -> adding = false; turn++; if (added) change { } }
        else LButton({ adding = true }, Modifier.takesRemote(turn)) { Text("Add Library") }
    }
}

/** What is about to be taken away, for as long as it is asked about. */
private class Removal(val question: String, val after: String, val button: String, val go: () -> Unit)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryCard(state: AppState, server: Server, library: ServerLibrary, showsRoom: Boolean, onRemove: () -> Unit, change: (suspend () -> Unit) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    var asking by remember { mutableStateOf<Removal?>(null) }
    var turn by remember { mutableIntStateOf(0) }
    Panel {
        Text(library.name, style = MaterialTheme.typography.titleMedium)
        Text("${LibraryKind.of(library.kind).title} · ${counted(library.items, "item")}", style = MaterialTheme.typography.labelMedium)
        val removal = asking
        if (removal != null) {
            Asked(removal) { asking = null; turn++ }
        } else if (picking) {
            FolderPicker(server) { path -> picking = false; turn++; if (path != null) change { server.addLibraryFolder(library.id, path) } }
        } else {
            library.folders.forEach { folder ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(folder.path, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    LButton({ asking = Removal("Stop reading this folder?", "${folder.path}\nWhat came from it leaves ${library.name}. The files on disk are not touched.",
                        "Remove Folder") { change { server.removeLibraryFolder(library.id, folder.id) } } }, primary = false) { Text("Remove") }
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                LButton({ picking = true }, Modifier.takesRemote(turn), primary = false) { Text("Add Folder") }
                LButton({ asking = Removal("Remove ${library.name}?", "Lumiere forgets this library and what you watched in it. The files on disk are not touched.",
                    "Remove Library", onRemove) }, primary = false) { Text("Remove Library") }
            }
            if (showsRoom) SwitchRow("In the Private Room", null, library.id in state.privateLibraries) { on -> change { state.setPrivate(library.id, on) } }
        }
    }
}

/** The question in the card's own place. The remote starts on keeping it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Asked(removal: Removal, close: () -> Unit) {
    Text(removal.question, style = MaterialTheme.typography.titleMedium)
    Text(removal.after, style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LButton(close, Modifier.takesRemote(), primary = false) { Text("Cancel") }
        LButton({ close(); removal.go() }, primary = false) { Text(removal.button, color = pillTint(Palette.danger)) }
    }
}

/** A new library: its folders, its name and its kind. [done] says whether it was made. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddLibrary(server: Server, done: (Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf(LibraryKind.Movies) }
    var paths by remember { mutableStateOf<List<String>>(emptyList()) }
    var picking by remember { mutableStateOf(true) }
    var turn by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }

    Panel {
        Text("New Library", style = MaterialTheme.typography.titleMedium)
        LField(name, { name = it }, label = "Name")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LibraryKind.entries.forEach { k -> LChip(kind == k, { kind = k }, { Text(k.title) }) }
        }
        Text(kind.note, style = MaterialTheme.typography.labelMedium)
        paths.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
        if (picking) FolderPicker(server) { path ->
            if (path != null && path !in paths) paths = paths + path
            if (path != null && name.isBlank()) name = path.substringAfterLast('/')
            picking = false
            turn++
        } else LButton({ picking = true }, Modifier.takesRemote(turn), primary = false) { Text(if (paths.isEmpty()) "Choose a Folder" else "Add Another Folder") }
        problem?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = Palette.danger) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            LButton({ done(false) }, primary = false) { Text("Cancel") }
            LButton({ scope.launch {
                tryTo { server.createLibrary(name.ifBlank { kind.title }, kind, paths) }.onSuccess { done(true) }.onFailure { problem = it.inWords() }
            } }, enabled = paths.isNotEmpty()) { Text("Add Library") }
        }
    }
}

/** Walks the server's disk a folder at a time. [done] is given the one chosen, or nothing. */
@Composable
private fun FolderPicker(server: Server, done: (String?) -> Unit) {
    var path by remember { mutableStateOf<String?>(null) }
    var moves by remember { mutableIntStateOf(1) }
    var tries by remember { mutableIntStateOf(0) }
    /** The folder above this one, and those in it. */
    var here by remember(path) { mutableStateOf<Result<Pair<String?, List<FolderEntry>>>?>(null) }
    LaunchedEffect(path, tries) { here = tryTo { server.browse(path) } }
    fun go(to: String?) { path = to; moves++ }

    Panel(Palette.canvas) {
        Text(path ?: "Choose a folder on the server", style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // The folder just opened has left the list, and the remote with it.
            path?.let { open -> LButton({ done(open) }, Modifier.takesRemote(moves)) { Text("Use This Folder") } }
            if (path != null) LButton({ go(here?.getOrNull()?.first) }, primary = false) { Text("Up") }
            LButton({ done(null) }, if (path == null) Modifier.takesRemote(moves) else Modifier, primary = false) { Text("Cancel") }
        }
        here?.fold({ (_, folders) ->
            folders.forEach { folder ->
                Row(Modifier.fillMaxWidth().focusCard { go(folder.path) }.padding(vertical = 8.dp, horizontal = 8.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Folder, null, Modifier.size(20.dp), Palette.textSecondary)
                    Text(folder.name, style = MaterialTheme.typography.bodyMedium, color = Palette.textPrimary)
                }
            }
            if (folders.isEmpty()) Text("No folders inside.", style = MaterialTheme.typography.bodySmall)
        }, { Unanswered(it.inWords()) { tries++ } })
    }
}

@Composable
private fun Panel(ground: Color = Palette.surface, content: @Composable ColumnScope.() -> Unit) =
    Column(Modifier.fillMaxWidth().background(ground, RoundedCornerShape(12.dp)).padding(12.dp), Arrangement.spacedBy(8.dp), content = content)
