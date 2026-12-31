package app.lumiere.android.music

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.audioUrl
import app.lumiere.android.player.Playback

/** A song as the player takes it: from the Mac, or this phone's own. A [private] one is not named on the lock screen. */
internal fun songItem(song: Item, server: Server?, private: Boolean): MediaItem = MediaItem.Builder()
    .setMediaId(song.id)
    .setUri(if (song.onPhone) song.id else server?.audioUrl(song.id))
    .setMediaMetadata(if (private) unnamed else MediaMetadata.Builder()
        .setTitle(song.name).setArtist(song.artistLine).setAlbumTitle(song.album)
        .setArtworkUri(if (song.onPhone) null else server?.let { Uri.parse(it.imageUrl(song.albumId ?: song.id, "Primary", null, 512)) })
        .build())
    .build()

/** All the lock screen may say of a private song. Each field is named, because the file's own tags fill whatever is not. */
@OptIn(UnstableApi::class)
private val unnamed = MediaMetadata.Builder().setTitle("Lumiere").setDisplayTitle("Lumiere").setSubtitle("").setDescription("")
    .setArtist("").setAlbumTitle("").setAlbumArtist("").setComposer("").setWriter("").setConductor("").setGenre("").setStation("")
    .setArtworkData(ByteArray(0), MediaMetadata.PICTURE_TYPE_OTHER).build()

/** Why [song] is not heard, in words. */
@OptIn(UnstableApi::class)
internal fun whyNot(error: PlaybackException, song: Item?): String = when {
    song?.onPhone == true -> "This song can't be played."
    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Couldn't reach the Mac."
    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> Playback.explain(error)
    else -> "This song can't be played here."
}
