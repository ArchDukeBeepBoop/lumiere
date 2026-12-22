package app.lumiere.android.ui

import app.lumiere.android.Device
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.size.Dimension
import coil.size.Size

/**
 * On the TV a chosen card is drawn a tenth larger (focusCard's lift), but Coil
 * decodes each picture at the card's resting size, so the lift enlarged
 * pixels: the card being looked at was the softest on screen. Every picture
 * is decoded at its chosen size instead, never wider than the screen; the
 * server is asked for as much (Device.artWidth).
 */
object FocusSize : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val w = chain.size.width
        val h = chain.size.height
        if (w !is Dimension.Pixels || h !is Dimension.Pixels) return chain.proceed(chain.request)
        val (lw, lh) = lifted(w.px, h.px, Device.screenPx)
        return chain.withSize(Size(lw, lh)).proceed(chain.request)
    }

    /** Both sides by the lift, unless that would pass the screen's width. Pure, so it is tested. */
    internal fun lifted(width: Int, height: Int, screen: Int): Pair<Int, Int> {
        val lift = minOf(Device.focusLift, screen.toFloat() / width.coerceAtLeast(1)).coerceAtLeast(1f)
        return Math.round(width * lift) to Math.round(height * lift)
    }
}
