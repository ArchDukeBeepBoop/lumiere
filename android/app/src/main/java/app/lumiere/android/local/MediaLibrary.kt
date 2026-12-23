package app.lumiere.android.local

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import app.lumiere.android.api.Item
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PhoneVideo(val uri: String, val name: String, val folder: String, val durationMs: Long, val added: Long)

/** The phone's own videos and songs, from Android's catalogue of them. Needs the media permissions, and throws when it will not answer. */
object MediaLibrary {
    /** What Android must allow before each is listed: one permission for both until Android 13. */
    val VIDEOS = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_VIDEO else Manifest.permission.READ_EXTERNAL_STORAGE
    val MUSIC = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    suspend fun videos(context: Context): List<PhoneVideo> {
        val base = MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DURATION, MediaStore.Video.Media.DATE_ADDED)
        return read(context, base, columns, null, "${MediaStore.Video.Media.DATE_ADDED} DESC") {
            PhoneVideo(ContentUris.withAppendedId(base, getLong(0)).toString(), getString(1) ?: "Video", getString(2) ?: "Videos", getLong(3), getLong(4))
        }
    }

    /** As [Item]s, so that they play and are drawn as the Mac's songs are. */
    suspend fun songs(context: Context): List<Item> {
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.DURATION)
        return read(context, base, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE") {
            Item(id = ContentUris.withAppendedId(base, getLong(0)).toString(), name = getString(1) ?: "Song", type = "Audio",
                artists = listOf(getString(2)?.takeIf { it != MediaStore.UNKNOWN_STRING } ?: "Unknown Artist"),
                album = getString(3) ?: "Unknown Album", albumId = getString(4), indexNumber = getInt(5) % 1000, runtimeTicks = getLong(6) * 10_000)
        }
    }

    private suspend fun <T> read(context: Context, from: Uri, columns: Array<String>, only: String?, order: String, row: Cursor.() -> T): List<T> =
        withContext(Dispatchers.IO) {
            val cursor = context.contentResolver.query(from, columns, only, null, order) ?: throw IOException("This device didn't list its files.")
            cursor.use { buildList { while (it.moveToNext()) add(it.row()) } }
        }
}
