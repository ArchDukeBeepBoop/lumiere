package app.lumiere.android.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.act
import app.lumiere.android.api.inWords
import app.lumiere.android.api.setMetadataKey
import app.lumiere.android.api.tryTo
import app.lumiere.android.roomDoor
import app.lumiere.android.setPrivate
import kotlinx.coroutines.launch

private val steps = listOf("Welcome", "Libraries", "Rooms", "Posters & Details", "Make It Yours", "Ready")

/**
 * The first-run guide. It opens by itself on a server with no libraries, and from Settings › Your Setup. Its buttons stay in
 * view under each step: a TV's remote is on them, and would otherwise be somewhere below the screen.
 */
@Composable
fun SetupScreen(state: AppState) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val form = LocalFormFactor.current
    // Each step starts at its top, not where the last one was left.
    val scroll = remember(step) { ScrollState(0) }
    val onward = remember { WayIn() }
    StartOn(onward.at)
    fun finish() { state.settings.setupDone = true; state.pop() }

    Column(Modifier.fillMaxSize().background(Palette.canvas).padding(horizontal = form.gutter)) {
        Column(Modifier.weight(1f).verticalScroll(scroll).padding(vertical = 24.dp).widthIn(max = 720.dp), Arrangement.spacedBy(14.dp)) {
            Text("Step ${step + 1} of ${steps.size} · ${steps[step]}", style = MaterialTheme.typography.labelLarge, color = Palette.accent)
            when (step) {
                0 -> Welcome()
                1 -> {
                    Heading("Add your libraries", "A library holds one kind of thing, such as films, shows or music. Choose the folders on the server that it reads.")
                    LibrariesEditor(state, showsRoom = false)
                }
                2 -> Rooms(state)
                3 -> Details(state)
                4 -> Choices(state)
                else -> Heading("You're ready", "Lumiere is reading your folders now. Titles appear as they're found, and posters follow. Settings › Your Setup has this guide, your libraries, and everything you've changed.")
            }
        }
        Row(Modifier.padding(vertical = 16.dp).entered(onward).focusGroup(), Arrangement.spacedBy(10.dp)) {
            if (step > 0) LButton({ step-- }, primary = false) { Text("Back") }
            LButton({ if (step < steps.lastIndex) step++ else finish() }, Modifier.wayIn(onward)) {
                Text(when (step) { 0 -> "Get Started"; steps.lastIndex -> "Start Watching"; else -> "Continue" })
            }
            if (step < steps.lastIndex) LButton(::finish, primary = false) { Text("Finish Later") }
        }
    }
}

@Composable
private fun Heading(title: String, detail: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium)
    Text(detail, style = MaterialTheme.typography.bodyLarge)
}

@Composable
private fun Welcome() {
    Heading("Welcome to Lumiere", "Your films, shows and music from your own disks, on your Mac, phone and TV. This takes a few minutes.")
    listOf(
        "Add your libraries" to "Choose the folders that hold your media. Nothing is moved, renamed or uploaded.",
        "Choose your rooms" to "Keep some libraries in a Private Room that stays out of sight until you open it.",
        "Fill in the details" to "Posters, stories, cast and collections come from The Movie Database.",
        "Make it yours" to "A few choices now. Settings has the rest.",
    ).forEach { (title, note) ->
        Column { Text(title, style = MaterialTheme.typography.titleMedium); Text(note, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun Rooms(state: AppState) {
    val libraries = serverLibraries(state.server ?: return)
    Heading("Choose your rooms", "The Private Room holds the libraries you'd rather keep to yourself. They stay off Home, search and Continue Watching until you open it.")
    libraries.problem?.let { Unanswered(it, again = libraries::again) }
    if (libraries.value?.isEmpty() == true) Text("Add a library first, then choose its room here.", style = MaterialTheme.typography.bodyMedium)
    libraries.value.orEmpty().forEach { library ->
        val private = library.id in state.privateLibraries
        SwitchRow(library.name, if (private) "In the Private Room" else "In the Main Room", private) { state.act { state.setPrivate(library.id, it) } }
    }
    val p = state.settings
    SwitchRow("Ask to unlock the Private Room", roomDoor(p), p.roomRequiresUnlock) { p.roomRequiresUnlock = it }
    val blurs = if (LocalFormFactor.current.isTv) p::tvBlursCovers else p::roomBlursCovers
    SwitchRow("Blur its covers", "Posters stay blurred until a title is opened.", blurs.get(), blurs::set)
}

@Composable
private fun Details(state: AppState) {
    val server = state.server ?: return
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    Heading("Posters and details", "Posters, stories, cast and film series come from The Movie Database (TMDB), with a free key of your own. Your server keeps it and never shows it again.")
    Text("1. Make a free account at themoviedb.org.\n2. In its Settings › API, ask for a key.\n3. Paste the long “API Read Access Token” here.",
        style = MaterialTheme.typography.bodyMedium)
    LField(token, { token = it }, label = "API Read Access Token", keys = KeyboardType.Password)
    LButton({ scope.launch {
        note = tryTo { server.setMetadataKey(token.trim()) }.fold({ token = ""; "Saved. The server is filling in your libraries now." }, { it.inWords() })
    } }, enabled = token.isNotBlank()) { Text("Save Key") }
    note?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    Text("Without a key, titles come from the file names and pictures from the videos themselves.", style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun Choices(state: AppState) {
    val p = state.settings
    Heading("Make it yours", "A few choices to start with. Each of them is in Settings too.")
    SwitchRow("Play the next episode automatically", null, p.playsNext) { p.playsNext = it }
    SwitchRow("Skip intros without asking", null, p.skipsIntros) { p.skipsIntros = it }
    SwitchRow("Subtitles on", null, p.subtitlesOn) { p.subtitlesOn = it }
    SwitchRow("Anime in Japanese with English subtitles", "In any library named Anime.", p.animeJapanese) { p.animeJapanese = it }
    if (LocalFormFactor.current.isTv) SwitchRow("One Up Next row", null, p.tvUpNextMerged) { p.tvUpNextMerged = it }
    else SwitchRow("Download on Wi-Fi only", null, p.downloadsWifiOnly) { p.downloadsWifiOnly = it }
}
