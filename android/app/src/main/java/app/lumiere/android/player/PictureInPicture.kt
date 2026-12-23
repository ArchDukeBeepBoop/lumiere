package app.lumiere.android.player

import android.app.Activity
import android.app.PictureInPictureParams
import android.util.Rational
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer

/** On a phone, the film carries on in a small window: from its button, or on leaving the app. */
object PictureInPicture {
    var player: ExoPlayer? = null
    var inPip by mutableStateOf(false)

    fun enter(activity: Activity) {
        val size = player?.videoSize ?: return
        val shape = if (size.width > 0 && size.height > 0) allowed(Rational(size.width, size.height)) else Rational(16, 9)
        // Switched off for the app in Android's own settings, or not on this phone: the film stays where it is.
        runCatching { activity.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(shape).build()) }
    }

    /** Android refuses anything wider than 2.39:1, or taller. */
    private fun allowed(shape: Rational): Rational = when {
        shape.toFloat() > 2.39f -> Rational(239, 100)
        shape.toFloat() < 1 / 2.39f -> Rational(100, 239)
        else -> shape
    }
}
