package app.lumiere.android.player

import app.lumiere.android.api.Item
import app.lumiere.android.api.findSubtitle
import app.lumiere.android.api.inWords
import app.lumiere.android.api.sidecars
import app.lumiere.android.api.syncSubtitles
import app.lumiere.android.api.tryTo
import app.lumiere.android.ui.Notice
import kotlinx.coroutines.launch

/** The file has none, so the Mac can be asked for some. */
internal val Film.lacksSubtitles: Boolean get() = !isOwn && item?.streams?.none { it.type == "Subtitle" } == true

/** It has some beside the file, whose timing the Mac can fit to the dialogue. */
internal val Film.hasSidecars: Boolean get() = item?.sidecars?.isNotEmpty() == true

internal fun Film.findSubtitles() = fromTheMac("Looking for subtitles…") {
    if (server.findSubtitle(it.id, state.settings.subtitleLanguage) == null) "No subtitles found" else null
}

internal fun Film.fitSubtitles() = fromTheMac("Fitting the subtitles to the dialogue. This takes a minute or two.") {
    if (server.syncSubtitles(it) == 0) return@fromTheMac "These subtitles couldn't be fitted"
    state.downloads.beside.forget(it)
    null
}

/** [work] gives what went wrong, or null: the title is then opened again where it was, with the new file. */
private fun Film.fromTheMac(doing: String, work: suspend (Item) -> String?) {
    val item = item ?: return
    // That stream starts its count wherever it was begun, so a file's times don't fit it.
    if (clock.restartAt != null) return Notice.show("The Mac converts the sound of this one, so subtitles from a file can't show with it.")
    Notice.show(doing)
    scope.launch { tryTo { work(item) }.getOrElse { it.inWords() }?.let { Notice.show(it) } ?: again() }
}
