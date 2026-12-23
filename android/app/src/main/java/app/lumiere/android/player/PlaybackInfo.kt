package app.lumiere.android.player

import androidx.annotation.OptIn
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.lumiere.android.ui.TvType
import kotlinx.coroutines.delay

/** The stream as this device decodes it, read once a second. */
@Composable
internal fun PlaybackInfo(player: ExoPlayer, modifier: Modifier) {
    val rows by produceState(figures(player), player) { while (true) { delay(1_000); value = figures(player) } }
    // Focusable, so that the remote has somewhere to rest.
    Column(modifier.fillMaxWidth().focusable().padding(horizontal = 14.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { (name, value) ->
            Row {
                Text(name, Modifier.weight(1f), style = TvType.meta)
                Text(value, style = TvType.body)
            }
        }
    }
}

/** "HDR10", "HLG", or null for an ordinary picture. */
@OptIn(UnstableApi::class)
internal fun hdrName(video: Format?): String? = when (video?.colorInfo?.colorTransfer) {
    C.COLOR_TRANSFER_ST2084 -> "HDR10"
    C.COLOR_TRANSFER_HLG -> "HLG"
    else -> null
}

@OptIn(UnstableApi::class)
private fun figures(player: ExoPlayer): List<Pair<String, String>> {
    val video = player.videoFormat
    val audio = player.audioFormat
    fun codec(f: Format?) = (f?.codecs ?: f?.sampleMimeType?.substringAfter('/'))?.uppercase()
    fun line(vararg parts: String?) = listOfNotNull(*parts).joinToString(" · ").ifEmpty { "Not known" }
    return listOf(
        "Resolution" to line(video?.let { "${it.width} × ${it.height}" }, video?.frameRate?.takeIf { it > 0 }?.let { "%.3g fps".format(it) }),
        "Video" to line(codec(video), video?.bitrate?.takeIf { it > 0 }?.let { "%.1f Mb/s".format(it / 1_000_000.0) }),
        "HDR" to (hdrName(video) ?: "None"),
        "Audio" to line(codec(audio), audio?.channelCount?.takeIf { it > 0 }?.let { "$it channels" }),
        "Buffer" to "${player.totalBufferedDuration / 1000} s ahead",
        "Dropped Frames" to "${player.videoDecoderCounters?.droppedBufferCount ?: 0}",
    )
}
