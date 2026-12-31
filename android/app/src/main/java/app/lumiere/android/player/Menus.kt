package app.lumiere.android.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.lumiere.android.Flavor
import app.lumiere.android.PrefNames
import app.lumiere.android.api.OtherDevice
import app.lumiere.android.handoff.called

/** One line of a menu over the film. */
internal sealed interface Entry {
    /** A small heading over a section. */
    data class Caption(val text: String) : Entry
    /** A choice, ticked when it is the current one. It [closes] the menu when chosen. */
    data class Choice(val label: String, val on: Boolean, val closes: Boolean = true, val act: () -> Unit) : Entry
    /** A row that opens a further list, its current value at the right. */
    data class Link(val label: String, val value: String?, val open: () -> List<Entry>) : Entry
    /** A row that does something and closes the menu. */
    data class Action(val label: String, val act: () -> Unit) : Entry
    /** Anything else: Playback Info's figures. */
    data class Custom(val content: @Composable (Modifier) -> Unit) : Entry
}

/** What Playback Speed offers, in hundredths. */
internal val SPEEDS = listOf(75, 100, 125, 150, 200)

/** 125 as "1.25×". */
internal fun speedName(v: Int): String = "${v / 100.0}×".replace(".0×", "×")

/** The film's menus, "Subtitles", "Audio" and "More": the same rows for the TV's list and for the headset's panel. */
internal fun Film.menu(kind: String): List<Entry> = when (kind) {
    "Subtitles" -> subtitleMenu()
    "Audio" -> audioMenu()
    else -> moreMenu()
}

/** Goes on on another device from the second it is at. Held here until it is taken there. */
internal fun Film.sendTo(to: OtherDevice) {
    val id = item?.id ?: return
    over = null
    player.pause()
    progress()
    handOn.send(to, id, clock.now()) { if (state.top === asked) leave() }
}

private fun <T> options(label: String, choices: List<Pair<T, String>>, now: () -> T, set: (T) -> Unit): Entry =
    Entry.Link(label, choices.firstOrNull { it.first == now() }?.second) {
        choices.map { (value, words) -> Entry.Choice(words, value == now(), closes = false) { set(value) } }
    }

private fun List<String>.numbered() = mapIndexed { i, words -> i to words }

private fun Film.subtitleMenu(): List<Entry> = buildList {
    val prefs = state.settings
    val tracks = subtitles()
    add(Entry.Choice("Off", tracks.none { it.selected }) { chooseSubtitles(null) })
    tracks.forEach { t -> add(Entry.Choice(t.label, t.selected) { chooseSubtitles(t) }) }
    add(Entry.Caption("Style"))
    add(options("Size", PrefNames.SIZES.numbered(), { prefs.subtitleSize }) { prefs.subtitleSize = it })
    add(options("Look", PrefNames.LOOKS.numbered(), { prefs.subtitleStyle }) { prefs.subtitleStyle = it })
    if (lacksSubtitles) add(Entry.Action("Find Subtitles") { findSubtitles() })
    if (hasSidecars) add(Entry.Action("Fix Subtitle Timing") { fitSubtitles() })
}

private fun Film.audioMenu(): List<Entry> = buildList {
    val prefs = state.settings
    audio().forEach { a -> add(Entry.Choice(a.label, a.selected) { chooseAudio(a) }) }
    add(Entry.Caption("Sound"))
    add(Entry.Choice("Night Sound", prefs.nightSound, closes = false) { prefs.nightSound = !prefs.nightSound })
    add(options("Dialogue Boost", PrefNames.BOOSTS.map { it to PrefNames.value("dialogueBoost", it) }, { prefs.dialogueBoost }) { prefs.dialogueBoost = it })
}

private fun Film.moreMenu(): List<Entry> = buildList {
    val prefs = state.settings
    add(options("Playback Speed", SPEEDS.map { it to speedName(it) }, { speed }) { speed = it })
    // The headset's screen takes the film's own shape, and has no lamp or tone to correct.
    if (!Flavor.quest) {
        add(options("Picture", listOf(false to "Fit", true to "Fill"), { prefs.fillsScreen }) { prefs.fillsScreen = it })
        add(options("Picture Tone", PrefNames.TONES.numbered(), { prefs.pictureTone }) { prefs.pictureTone = it })
        add(options("Lamp", listOf(false to "As set", true to "Brightest"), { prefs.lampBright }) { prefs.lampBright = it })
    }
    add(Entry.Link("Sleep Timer", SleepTimer.label) {
        SleepTimer.CHOICES.map { v -> Entry.Choice(SleepTimer.name(v), v == SleepTimer.chosen) { SleepTimer.set(v) } }
    })
    val others = handOn.devices
    if (others.isNotEmpty()) add(Entry.Link("Continue On", null) { others.map { Entry.Action(it.called) { sendTo(it) } } })
    add(Entry.Caption("Diagnostics"))
    add(Entry.Link("Playback Info", null) { listOf(Entry.Custom { PlaybackInfo(player, it) }) })
}
