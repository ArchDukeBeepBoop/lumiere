package app.lumiere.android.downloads

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.produceState
import app.lumiere.android.AppState
import app.lumiere.android.OnePerApp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.itemJson
import app.lumiere.android.api.parseItem
import app.lumiere.android.appScope
import app.lumiere.android.ui.Notice
import app.lumiere.android.ui.byNumber
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * One saved title: its file and how large it should be, and the item as the server described it, for offline. [kept]: saved
 * by itself, as the next episode of what is being watched.
 */
data class Download(val id: String, val systemId: Long, val file: File, val item: Item, val size: Long = 0, val kept: Boolean = false) {
    /** Watched to the end since it was saved, going by the title as the Mac has it [now]. */
    fun watchedSince(now: Item): Boolean = now.played && now.playCount > item.playCount
}

/** How a download is getting on; [share] of it, from 0 to 1, has come. */
data class Arrival(val stage: Stage, val share: Float = 1f) {
    enum class Stage { Saved, Coming, Waiting, Failed }

    val saved get() = stage == Stage.Saved
    val onItsWay get() = stage == Stage.Coming || stage == Stage.Waiting
}

/**
 * Titles kept on the device. Android's own DownloadManager fetches them, so a download goes on when the app is closed.
 * They are in the app's own folder, which other apps can't see and which goes with the app.
 */
class Downloads(private val context: Context) {
    private val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "lumiere").apply { mkdirs() }
    val all = mutableStateListOf<Download>()
    internal val beside = SideFiles(dir)
    /** Off the list, with their files still here until their time is up. */
    private val leaving = HashMap<String, Pair<Download, Job>>()

    init {
        dir.listFiles { f -> f.name.endsWith(".json") }?.forEach { meta ->
            runCatching {
                val o = JSONObject(meta.readText())
                val item = o.getJSONObject("item")
                all += Download(o.getString("id"), o.getLong("system"), File(o.getString("file")), parseItem(item), sizeOf(item), o.optBoolean("kept"))
            }
        }
    }

    fun find(id: String): Download? = all.firstOrNull { it.id == id }

    /** The file, once it has finished arriving; null while it is still on the way. */
    fun playable(id: String): File? = find(id)?.takeIf { arrivals(listOf(it))[id]?.saved == true }?.file

    /** Bytes on the device now, plus what is still to arrive. */
    fun usedBytes(): Long = all.toList().sumOf { maxOf(it.file.length(), it.size) }

    /**
     * Starts saving a title. False when it would go past [capGb], the space Settings allows.
     * [private]: from the private room, so the system's notification does not name it.
     */
    fun start(server: Server, itemJson: JSONObject, wifiOnly: Boolean, capGb: Int, private: Boolean, kept: Boolean): Boolean {
        val item = parseItem(itemJson)
        if (find(item.id) != null || putBack(item.id)) return true
        val size = sizeOf(itemJson)
        if (capGb > 0 && usedBytes() + size > capGb * 1_000_000_000L) return false
        val ext = itemJson.optString("Container").substringBefore(',').ifEmpty { "mkv" }
        val file = File(dir, "${item.id}.$ext")
        val request = DownloadManager.Request(Uri.parse(server.streamUrl(item.id, item.mediaSourceId)))
            .addRequestHeader("Authorization", server.authorization())
            .setTitle(notificationTitle(item, private))
            .setDescription("Lumiere")
            .setDestinationUri(Uri.fromFile(file))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setAllowedOverMetered(!wifiOnly)
            .setAllowedOverRoaming(false)
        val systemId = manager.enqueue(request)
        File(dir, "${item.id}.json").writeText(
            JSONObject().put("id", item.id).put("system", systemId).put("file", file.path).put("kept", kept).put("item", itemJson).toString()
        )
        all += Download(item.id, systemId, file, item, size, kept)
        return true
    }

    fun remove(id: String) {
        val gone = find(id) ?: return
        all.remove(gone)
        delete(gone)
    }

    /** Takes a title off the list at once, and off the device [after] that many milliseconds. Until then [putBack] has it again. */
    fun letGo(id: String, after: Long) {
        val gone = find(id) ?: return
        all.remove(gone)
        leaving[id] = gone to appScope.launch(Dispatchers.Main) { delay(after); leaving.remove(id); delete(gone) }
    }

    fun putBack(id: String): Boolean {
        val (download, end) = leaving.remove(id) ?: return false
        end.cancel()
        return all.add(download)
    }

    private fun delete(download: Download) {
        manager.remove(download.systemId)
        // The video, what is known of it, and its subtitles.
        dir.listFiles { f -> f.name.startsWith("${download.id}.") }?.forEach { it.delete() }
    }

    /** How each of [these] is getting on, by its title's id: one question to the system for them all. */
    fun arrivals(these: List<Download> = all.toList()): Map<String, Arrival> {
        if (these.isEmpty()) return emptyMap()
        val listed = HashMap<Long, Arrival>()
        manager.query(DownloadManager.Query().setFilterById(*LongArray(these.size) { these[it].systemId })).use { c ->
            val id = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val status = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val come = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val whole = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            while (c.moveToNext()) listed[c.getLong(id)] = arrival(c.getInt(status), c.getLong(come), c.getLong(whole))
        }
        // The system forgets a download in time: then the file itself says whether it all came.
        return these.associate { it.id to (listed[it.systemId] ?: Arrival(if (isWhole(it.file.length(), it.size)) Arrival.Stage.Saved else Arrival.Stage.Failed)) }
    }

    companion object : OnePerApp<Downloads>({ Downloads(it) }) {
        internal fun notificationTitle(item: Item, private: Boolean): String = when {
            private -> "Lumiere"
            item.seriesName != null -> "${item.seriesName} · ${item.name}"
            else -> item.name
        }

        internal fun arrival(status: Int, come: Long, whole: Long): Arrival = when (status) {
            DownloadManager.STATUS_SUCCESSFUL -> Arrival(Arrival.Stage.Saved)
            DownloadManager.STATUS_FAILED -> Arrival(Arrival.Stage.Failed)
            DownloadManager.STATUS_RUNNING -> Arrival(Arrival.Stage.Coming, if (whole > 0) come.toFloat() / whole else 0f)
            else -> Arrival(Arrival.Stage.Waiting)
        }

        /** Whether a file the system no longer lists arrived whole. Older downloads did not note their size. */
        internal fun isWhole(length: Long, size: Long): Boolean = length > 0 && length >= size

        private fun sizeOf(itemJson: JSONObject): Long = itemJson.optJSONArray("MediaSources")?.optJSONObject(0)?.optLong("Size") ?: 0L
    }
}

/** Films and shows by name, and a show's episodes as they follow each other. The folder they are read from has no order. */
internal val shelfOrder = compareBy<Download>({ byNumber(it.item.heading) }, { it.item.parentIndexNumber ?: 0 }, { it.item.indexNumber ?: 0 })

/** What is saved here that this room may show, in order. */
internal fun AppState.shownDownloads(): List<Download> = downloads.all.filter { !hides(it.item.libraryId) }.sortedWith(shelfOrder)

/** Takes a download off this device. It can be had back for as long as the notice shows. */
internal fun AppState.letGo(download: Download) {
    downloads.letGo(download.id, Notice.UNDO_MS + 1_000)
    Notice.show("Download removed") { downloads.putBack(download.id) }
}

/** How the downloads are getting on, looked at each second while one is on its way. Null until the first look. */
@Composable
fun arrivalsOf(downloads: Downloads): Map<String, Arrival>? {
    val now by produceState<Map<String, Arrival>?>(null, downloads.all.toList()) {
        do {
            value = withContext(Dispatchers.IO) { downloads.arrivals() }
            delay(1_000)
        } while (value.orEmpty().values.any { it.onItsWay })
    }
    return now
}

/**
 * Saves a title to the device, by the limits Settings gives; false when there is no room for it. Throws when the server
 * cannot be reached. [kept]: nobody asked for it, so it goes once it has been watched.
 */
suspend fun AppState.download(id: String, kept: Boolean = false): Boolean {
    val server = server ?: return false
    val userId = session?.userId ?: return false
    val json = server.itemJson(userId, id)
    val item = parseItem(json)
    if (!downloads.start(server, json, settings.downloadsWifiOnly, settings.downloadCapGb, isPrivate(item.libraryId), kept)) return false
    downloads.beside.fetch(server, item)
    return true
}
