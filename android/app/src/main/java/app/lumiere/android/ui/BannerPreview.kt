package app.lumiere.android.ui

import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import app.lumiere.android.AppState
import app.lumiere.android.api.Item
import app.lumiere.android.api.MediaStream
import app.lumiere.android.api.Server
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.player.Playback
import kotlinx.coroutines.delay

/** A silent stretch of the title the spotlight has rested on, from a quarter of the way in, over its still. One decoder, let go as soon as the spotlight is left. */
@Composable
internal fun BannerPreview(state: AppState, item: Item, server: Server) {
    if (!state.settings.bannerPreviews || RoomTheme.blursCovers || !item.isPlayable || !playsOverAPage(item.streams.firstOrNull { it.type == "Video" })) return
    key(item.id) {
        var rested by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { delay(6_000); rested = true; delay(90_000); rested = false }
        if (rested) Glimpse(item, server)
    }
}

/** HDR over a page is washed out, or switches the TV over. Few devices decode H.264 in 10 bits. */
internal fun playsOverAPage(video: MediaStream?): Boolean = video == null || !(video.isHdr || video.codec == "h264" && (video.bitDepth ?: 8) > 8)

@OptIn(UnstableApi::class)
@Composable
private fun Glimpse(item: Item, server: Server) {
    val context = LocalContext.current
    var drawn by remember { mutableStateOf(false) }
    var shape by remember { mutableFloatStateOf(CardShape.Wide.ratio) }
    val player = remember {
        Playback.silent(context, server).apply {
            addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { drawn = true }
                override fun onVideoSizeChanged(size: VideoSize) { if (size.height > 0) shape = size.width * size.pixelWidthHeightRatio / size.height }
            })
            setMediaItem(MediaItem.fromUri(server.streamUrl(item.id, item.mediaSourceId)), (item.runtimeTicks ?: 0) * 1000 / TICKS_PER_SECOND / 4)
            prepare()
            play()
        }
    }
    DisposableEffect(Unit) { onDispose { player.release() } }
    // The view must be there for a first frame to be drawn on it: it is, unseen.
    val shown = animateFloatAsState(if (drawn) 1f else 0f, tween(800), label = "glimpse")
    AndroidView({ TextureView(it).also(player::setVideoTextureView) }, Modifier.fillMaxSize().graphicsLayer {
        // The view stretches the picture to fill it: drawn out again until it has its own shape, and covers the page.
        val stretch = shape / (size.width / size.height)
        scaleX = maxOf(1f, stretch)
        scaleY = maxOf(1f, 1 / stretch)
        alpha = shown.value
    })
}
