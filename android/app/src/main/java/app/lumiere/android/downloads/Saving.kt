package app.lumiere.android.downloads

import app.lumiere.android.AppState
import app.lumiere.android.Prefs
import app.lumiere.android.act
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.itemJson
import app.lumiere.android.api.parseItem
import app.lumiere.android.api.tryTo
import app.lumiere.android.player.Compatibility
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.counted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** What came of asking for a title to be saved. */
internal sealed interface Saving {
    /** [note]: what to know of it once it is here. */
    data class Started(val note: String? = null) : Saving
    data class NoRoom(val why: String) : Saving
    /** This device could never show it, so it isn't fetched. */
    data class CantPlay(val why: String) : Saving
}

/** Saves titles to this device within the limits Settings gives. Throws when the Mac can't be reached. */
internal class Saver(val downloads: Downloads, val server: Server, val userId: String, private val prefs: Prefs, private val isPrivate: (String?) -> Boolean) {
    /** [kept]: nobody asked for it, so it goes once it has been watched. */
    suspend fun save(id: String, kept: Boolean = false): Saving {
        val json = server.itemJson(userId, id)
        val item = parseItem(json)
        Compatibility.videoProblem(item.streams.firstOrNull { it.type == "Video" })?.let { return Saving.CantPlay(it) }
        if (!downloads.start(server, json, prefs.downloadsWifiOnly, prefs.downloadCapGb, isPrivate(item.libraryId), kept)) return Saving.NoRoom(noRoom(prefs.downloadCapGb))
        downloads.beside.fetchAll(server, item)
        return Saving.Started("This device can't decode its sound, so it is silent without the Mac.".takeIf { Compatibility.soundNeedsMac(item) })
    }

    /** One after another, until there is no room. One that can't be played here is passed over. */
    suspend fun saveAll(ids: List<String>, kept: Boolean = false): List<Saving> {
        // What came before this isn't part of it.
        withContext(Dispatchers.IO) { downloads.arrivals() }
        val came = ArrayList<Saving>()
        for (id in ids) { came += save(id, kept); if (came.last() is Saving.NoRoom) break }
        return came
    }

    /** What stands beside the titles already here, where it hasn't come yet. */
    suspend fun complete() { for (one in downloads.all.toList()) tryTo { downloads.beside.fetchAll(server, one.item) } }

    companion object {
        /** No limit is 0 in Settings, which is no figure to tell anyone. */
        internal fun noRoom(capGb: Int) =
            if (capGb > 0) "There's no room for it. Settings lets downloads use $capGb GB." else "There's no room for it on this device."
    }
}

internal val AppState.saver: Saver? get() {
    val server = server ?: return null
    return Saver(downloads, server, session?.userId ?: return null, settings, ::isPrivate)
}

/** One title, and what is to be known of it. */
suspend fun AppState.save(item: Item) {
    when (val came = saver?.saveAll(listOf(item.id))?.firstOrNull() ?: return) {
        is Saving.Started -> Notice.show("Downloading", came.note)
        is Saving.NoRoom -> Notice.failed(came.why)
        is Saving.CantPlay -> Notice.failed(came.why)
    }
}

/** Several, and what came of them. */
internal suspend fun AppState.save(ids: List<String>, one: String = "episode") {
    val came = saver?.saveAll(ids) ?: return
    if (came.all { it is Saving.Started }) Notice.show(told(came, one)) else Notice.failed(told(came, one))
}

/** "Downloading 4 episodes. There's no room for the rest." */
internal fun told(came: List<Saving>, one: String): String {
    val started = came.count { it is Saving.Started }
    val cant = came.filterIsInstance<Saving.CantPlay>()
    val full = came.firstNotNullOfOrNull { (it as? Saving.NoRoom)?.why }
    if (started == came.size) return "Downloading ${counted(started, one)}"
    return listOfNotNull(
        "Downloading ${counted(started, one)}.".takeIf { started > 0 },
        full?.let { if (started > 0) "There's no room for the rest." else it },
        cant.firstOrNull()?.let { if (cant.size == came.size) it.why else "This device can't play ${cant.size} of them." },
    ).joinToString(" ")
}

/** Keeps the next [count] episodes of [show] on this device from now on, or no longer for 0. What is here already stays. */
internal fun AppState.keep(show: Item, count: Int) {
    val kept = KeptShow(show.id, show.name, show.libraryId, count)
    KeptShows.of(app).keep(kept)
    ShowKeeper.schedule(app)
    if (count == 0) return Notice.show("No longer kept ready")
    Notice.show("The next $count episodes will be here")
    act {
        val came = ShowKeeper.begin(saver ?: return@act, kept)
        if (came.any { it !is Saving.Started }) Notice.failed(told(came, "episode"))
    }
}

/** What is saved is made whole and the kept shows are brought up to date, a moment after Lumiere opens or a video closes. */
internal suspend fun AppState.keepUp() {
    delay(5_000)
    val saver = saver ?: return
    ShowKeeper.schedule(app)
    saver.complete()
    ShowKeeper.topUp(saver, KeptShows.of(app).shows)
}
