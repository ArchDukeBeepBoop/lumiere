package app.lumiere.android.spatial

import android.os.Handler
import android.os.Looper
import app.lumiere.android.ui.ArtColour
import okhttp3.OkHttpClient

/**
 * A place's light tinted toward the film's own colour. The headset draws the film itself, so its frames never reach the
 * app: the colour is averaged from a tiny copy of the title's backdrop, once per film.
 */
object FilmLight {
    data class Rgb(val r: Float, val g: Float, val b: Float)

    /** Set by the theater from Settings. */
    var enabled: () -> Boolean = { true }

    /** How far the light leans toward the film's colour. */
    const val STRENGTH = 0.35f

    /** The albedo for a picture at [brightness] under [tint]. */
    fun light(brightness: Float, tint: Rgb?): Triple<Float, Float, Float> {
        if (tint == null) return Triple(brightness, brightness, brightness)
        // At full strength, so a dark backdrop tints rather than dims.
        val peak = maxOf(tint.r, tint.g, tint.b).coerceAtLeast(1e-3f)
        fun ch(c: Float) = brightness * (1 - STRENGTH + STRENGTH * (c / peak))
        return Triple(ch(tint.r), ch(tint.g), ch(tint.b))
    }

    /** The colour of the image at [url], through the signed-in [http]; [done] on the main thread, null on failure. */
    fun fetch(http: OkHttpClient, url: String, done: (Rgb?) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        Thread {
            val c = ArtColour.read(http, url)?.let { Rgb(it.r, it.g, it.b) }
            main.post { done(c) }
        }.start()
    }
}
