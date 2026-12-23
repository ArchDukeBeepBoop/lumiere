package app.lumiere.android.player

import android.content.Intent
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import app.lumiere.android.api.Item
import app.lumiere.android.music.PlaybackService

/**
 * On a phone, what happens when the app is left or the screen goes off. With Settings' "Sound with the screen off", the
 * sound goes on and the lock screen has its controls. Otherwise the film pauses, unless it went into its small window. A
 * private title always pauses, so the lock screen never names one.
 */
@Composable
internal fun VideoSession(film: Film) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val item = film.item
    val shown = item?.takeIf { film.state.settings.videoInBackground && !film.isPrivate }
    DisposableEffect(film, shown?.id) {
        if (shown != null) {
            PlaybackService.video = titled(film.player, shown)
            context.startService(Intent(context, PlaybackService::class.java))
        }
        val leaving = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && shown == null && !PictureInPicture.inPip) film.player.pause()
        }
        lifecycle.addObserver(leaving)
        onDispose {
            lifecycle.removeObserver(leaving)
            if (shown != null) PlaybackService.video = null
        }
    }
}

/** The player as the lock screen sees it: the title's name and its show's. */
@OptIn(UnstableApi::class)
private fun titled(player: Player, item: Item): Player = object : ForwardingPlayer(player) {
    override fun getMediaMetadata(): MediaMetadata = MediaMetadata.Builder()
        .setTitle(item.name)
        .setArtist(if (item.isEpisode) listOfNotNull(item.seriesName, item.episodeLabel).joinToString(" · ") else item.year?.toString())
        .build()
}
