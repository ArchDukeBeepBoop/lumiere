package app.lumiere.android.local

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.mutableStateOf
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.music.listen

/** A video or a song from the phone: where it is, and its name. */
data class LocalEntry(val uri: String, val name: String, val video: Boolean)

/** A video of the phone's as the player knows its titles. */
internal fun LocalEntry.asTitle() = Item(id = uri, name = name.substringBeforeLast('.'), type = "Video")

/** Files chosen through Android's own picker, which needs no permission. The last few are kept readable, for playing again. */
object LocalFiles {
    val recent = mutableStateOf<List<LocalEntry>>(emptyList())

    private fun prefs(context: Context) = context.getSharedPreferences("lumiere.local", Context.MODE_PRIVATE)

    fun load(context: Context) {
        recent.value = prefs(context).getString("recent", null).orEmpty().split('\n').mapNotNull { line ->
            line.split('\t').takeIf { it.size == 3 }?.let { (uri, name, kind) -> LocalEntry(uri, name, kind == "v") }
        }
    }

    fun remember(context: Context, uri: Uri): LocalEntry {
        // Refused for some files: they open now, and not after a restart.
        runCatching { context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val entry = LocalEntry(uri.toString(), nameOf(context, uri), context.contentResolver.getType(uri)?.startsWith("audio") != true)
        recent.value = (listOf(entry) + recent.value.filter { it.uri != entry.uri }).take(20)
        prefs(context).edit().putString("recent",
            recent.value.joinToString("\n") { "${it.uri}\t${it.name.replace('\t', ' ')}\t${if (it.video) "v" else "a"}" }).apply()
        return entry
    }

    fun forget(context: Context) {
        recent.value = emptyList()
        prefs(context).edit().remove("recent").apply()
    }

    private fun nameOf(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Video"

    /** A video or song handed over by another app ("Open with"), or null. */
    fun fromIntent(context: Context, intent: Intent?): LocalEntry? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        val uri = intent.data ?: return null
        val type = intent.type ?: context.contentResolver.getType(uri) ?: return null
        if (!type.startsWith("video/") && !type.startsWith("audio/")) return null
        return LocalEntry(uri.toString(), nameOf(context, uri), type.startsWith("video/"))
    }
}

/** Plays a file: a video in the player with the rest of [among] after it, a song in the music player. */
fun AppState.play(file: LocalEntry, among: List<LocalEntry> = listOf(file)) {
    if (file.video) return push(Screen.Player(file.uri, null, own = among))
    listen(listOf(Item(id = file.uri, name = file.name.substringBeforeLast('.'), type = "Audio")))
    if (top != Screen.NowPlaying) push(Screen.NowPlaying)
}
