package app.lumiere.android.player

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/**
 * Where playback is, in the file's own time. Usually the player's position. Audio the server converts arrives as a
 * stream that starts wherever it was asked to: seeking asks for it again from the new point, and [offset] is added here.
 */
internal class Clock(val player: ExoPlayer) {
    var offset = 0.0
    /** The title's length as the server tells it, for as long as the player doesn't know the file's. */
    var runtime = 0.0
    /** Set when converting: loads the stream again from a point, in seconds. */
    var restartAt: ((Double) -> Unit)? = null

    fun now(): Double = offset + player.currentPosition.coerceAtLeast(0) / 1000.0

    fun duration(): Double = player.duration.takeIf { restartAt == null && it > 0 }?.div(1000.0) ?: runtime

    fun seek(seconds: Double) {
        val to = seconds.coerceIn(0.0, duration().takeIf { it > 0 } ?: Double.MAX_VALUE)
        val restart = restartAt
        if (restart != null) { offset = to; restart(to) } else player.seekTo((to * 1000).toLong())
    }
}

/** Whether Play/Pause offers Play, as Media3's own controls decide it. Not isPlaying, which is false while a film only loads. */
internal fun offersPlay(playWhenReady: Boolean, state: Int, suppressed: Boolean): Boolean =
    !playWhenReady || state == Player.STATE_IDLE || state == Player.STATE_ENDED || suppressed

internal val Player.offersPlay: Boolean
    get() = offersPlay(playWhenReady, playbackState, playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE)

internal fun Player.toggle() { if (offersPlay) play() else pause() }
