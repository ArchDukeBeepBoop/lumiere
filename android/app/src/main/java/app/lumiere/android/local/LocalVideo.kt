package app.lumiere.android.local

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import app.lumiere.android.AppState
import app.lumiere.android.player.ImmersiveLandscape
import app.lumiere.android.ui.Notice

/** A video on this phone, sideways, with the rest of its folder after it. The Mac is told nothing: it does not have it. */
@OptIn(UnstableApi::class)
@Composable
fun LocalVideoScreen(state: AppState, files: List<LocalEntry>, start: Int) {
    val context = LocalContext.current
    ImmersiveLandscape(enabled = true)
    val player = remember {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true).build().apply {
                setMediaItems(files.map { MediaItem.fromUri(Uri.parse(it.uri)) }, start.coerceIn(files.indices), 0)
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) = Notice.failed("This video can't be played here.")
                })
                prepare()
                play()
            }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    // Out of sight there would be nothing to stop its sound with.
    LifecycleStartEffect(player) { onStopOrDispose { player.pause() } }
    BackHandler { state.pop() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView({ view ->
            PlayerView(view).apply {
                this.player = player
                keepScreenOn = true
                // Android lays a pale film over a whole view that has the keys.
                defaultFocusHighlightEnabled = false
                setShowNextButton(files.size > 1)
                setShowPreviousButton(files.size > 1)
            }
        }, Modifier.fillMaxSize())
    }
}
