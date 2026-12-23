package app.lumiere.android.ui

import app.lumiere.android.Device
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.size.Dimension
import coil.size.Size

/** Decodes a TV's pictures at the size of a chosen card, which is drawn a tenth larger than the rest. At the resting size it would be the softest on screen. */
object FocusSize : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val w = chain.size.width
        val h = chain.size.height
        if (w !is Dimension.Pixels || h !is Dimension.Pixels) return chain.proceed(chain.request)
        val (lw, lh) = lifted(w.px, h.px, Device.screenPx)
        return chain.withSize(Size(lw, lh)).proceed(chain.request)
    }

    /** Both sides by the lift, but never past the [screen]'s width. */
    internal fun lifted(width: Int, height: Int, screen: Int): Pair<Int, Int> {
        val lift = minOf(Device.focusLift, screen.toFloat() / width.coerceAtLeast(1)).coerceAtLeast(1f)
        return Math.round(width * lift) to Math.round(height * lift)
    }
}
