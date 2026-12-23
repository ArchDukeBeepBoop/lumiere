package app.lumiere.android.player

import android.media.audiofx.DynamicsProcessing
import android.media.audiofx.LoudnessEnhancer
import android.os.Build
import androidx.annotation.OptIn
import androidx.annotation.RequiresApi
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import app.lumiere.android.Prefs
import java.util.Calendar

/**
 * What small speakers need, on the film's own sound only: the dialogue boost, and night sound, which brings loud and quiet
 * closer together so that neither wakes the house nor gets lost.
 */
class Sound {
    private data class Wanted(val session: Int, val boost: Int, val night: Boolean)

    private var now: Wanted? = null
    private var boost: LoudnessEnhancer? = null
    private var night: DynamicsProcessing? = null

    /** Follows the settings and the hour. Nothing is touched while neither has changed. */
    @OptIn(UnstableApi::class)
    fun follow(player: ExoPlayer, prefs: Prefs, hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        val late = prefs.nightAuto && isLate(hour)
        val wanted = Wanted(player.audioSessionId, if (late) maxOf(prefs.dialogueBoost, 3) else prefs.dialogueBoost, prefs.nightSound || late)
        if (wanted.session == 0 || wanted == now) return
        if (wanted.session != now?.session) release()
        now = wanted
        // Some devices have neither effect. The film plays on without.
        runCatching { boostBy(wanted) }
        if (Build.VERSION.SDK_INT >= 28) runCatching { quieten(wanted) }
    }

    private fun boostBy(wanted: Wanted) {
        if (wanted.boost == 0) { boost?.enabled = false; return }
        val effect = boost ?: LoudnessEnhancer(wanted.session).also { boost = it }
        effect.setTargetGain(wanted.boost * 100)
        effect.enabled = true
    }

    @RequiresApi(28)
    private fun quieten(wanted: Wanted) {
        if (!wanted.night) { night?.enabled = false; return }
        val effect = night ?: DynamicsProcessing(0, wanted.session, null).also { night = it }
        for (channel in 0 until 2) effect.setLimiterByChannelIndex(channel, DynamicsProcessing.Limiter(true, true, 0, 1f, 60f, 10f, -10f, 0f))
        effect.setPreEqBandAllChannelsTo(0, DynamicsProcessing.EqBand(true, 20000f, 6f))
        effect.enabled = true
    }

    fun release() {
        runCatching { boost?.release() }
        runCatching { night?.release() }
        boost = null; night = null; now = null
    }

    companion object {
        fun isLate(hour: Int): Boolean = hour >= 22 || hour < 6
    }
}
