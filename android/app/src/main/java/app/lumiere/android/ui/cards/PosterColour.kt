package app.lumiere.android.ui.cards

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AndroidColor
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import app.lumiere.android.Device
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Stock
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.pixels
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/** The colour a card is printed in: its poster's strongest. Null for a grey poster, or before it is known. */
class PosterColour(private val argb: Int? = null) {
    private val hsv = argb?.let { FloatArray(3).also { out -> AndroidColor.colorToHSV(argb, out) } }

    /** The colour at one [brightness], so that words over it read the same on every card. */
    fun shade(brightness: Float): Color = hsv?.let { Color(AndroidColor.HSVToColor(floatArrayOf(it[0], it[1] * 0.85f, brightness))) } ?: Stock.tapeShell

    /** What the words are printed on: the page's own surface with a breath of the colour in it. */
    val stock: Color get() = argb?.let { Color(it).copy(alpha = 0.24f).compositeOver(Palette.surface) } ?: Palette.surface

    companion object {
        const val SPINE = 0.40f
        const val STRIPE = 0.62f
        const val BAR = 0.34f
        private val known = LruCache<String, PosterColour>(400)

        /** The strongest colour of [pixels]: the hue that has the most of them, each counted by how much colour it has. */
        fun strongest(pixels: IntArray): Int? {
            val weight = FloatArray(12); val sums = Array(12) { FloatArray(3) }
            for (p in pixels) {
                val r = (p shr 16 and 0xFF) / 255f; val g = (p shr 8 and 0xFF) / 255f; val b = (p and 0xFF) / 255f
                val top = max(r, max(g, b)); val span = top - min(r, min(g, b))
                if (top < 0.12f || span < 0.12f * top + 0.03f) continue
                val hue = when (top) { r -> (g - b) / span; g -> 2 + (b - r) / span; else -> 4 + (r - g) / span }.let { if (it < 0) it + 6 else it }
                val bin = (hue * 2).toInt().coerceIn(0, 11)
                val w = span * span
                weight[bin] += w; sums[bin][0] += r * w; sums[bin][1] += g * w; sums[bin][2] += b * w
            }
            val best = weight.indices.maxBy { weight[it] }
            if (weight[best] <= pixels.size * 0.0004f) return null
            val (r, g, b) = sums[best].map { (it / weight[best] * 255).toInt() }
            return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }

        /** [item]'s, from a tiny copy of its poster. */
        suspend fun of(item: Item, server: Server): PosterColour {
            val url = imageFor(item, server, CardShape.Poster, 48) ?: return PosterColour()
            known[url]?.let { return it }
            val pixels = withContext(Dispatchers.IO) { bitmapAt(server, url)?.run { pixels().also { recycle() } } } ?: return PosterColour()
            return PosterColour(strongest(pixels)).also { known.put(url, it) }
        }
    }
}

private fun bitmapAt(server: Server, url: String) = runCatching {
    server.http.newCall(Request.Builder().url(url).build()).execute().use { answer -> answer.body?.byteStream()?.let(BitmapFactory::decodeStream) }
}.getOrNull()

@Composable
internal fun posterColour(item: Item, server: Server): PosterColour {
    val colour by produceState(PosterColour(), item.id, item.primaryTag) { value = PosterColour.of(item, server) }
    return colour
}

/** A poster as its pencil drawing: how much darker each spot is than the ground round it. The Mac's PencilSketch. */
object Pencil {
    private const val WIDE = 160
    private val drawn = LruCache<String, ImageBitmap>(if (Device.lowMemory) 8 else 24)

    suspend fun of(item: Item, server: Server): ImageBitmap? {
        val url = imageFor(item, server, CardShape.Poster, WIDE) ?: return null
        drawn[url]?.let { return it }
        return withContext(Dispatchers.Default) {
            val from = withContext(Dispatchers.IO) { bitmapAt(server, url) } ?: return@withContext null
            val w = from.width; val h = from.height
            if (w < 9 || h < 9) return@withContext null
            val lines = opacity(from.pixels().map { grey(it) }.toFloatArray(), w, h)
            from.recycle()
            val ink = IntArray(w * h) { (lines[it] shl 24) or 0xFFFFFF }
            Bitmap.createBitmap(ink, w, h, Bitmap.Config.ARGB_8888).asImageBitmap()
        }?.also { drawn.put(url, it) }
    }

    private fun grey(p: Int) = ((p shr 16 and 0xFF) * 0.299f + (p shr 8 and 0xFF) * 0.587f + (p and 0xFF) * 0.114f) / 255f

    /** How strong the pencil is at each spot, 0 to 255. */
    internal fun opacity(grey: FloatArray, w: Int, h: Int): IntArray {
        val fine = blur(grey, w, h, 1); val wide = blur(blur(grey, w, h, 3), w, h, 3)
        val dark = FloatArray(w * h) { max(0f, (wide[it] - fine[it]) / (wide[it] + 0.08f)) }
        // The strongest lines are full strength, and the rest follow.
        val top = dark.sortedArray()[min(dark.size - 1, dark.size * 965 / 1000)] + 0.02f
        return IntArray(w * h) { i ->
            val x = i % w; val y = i / w
            if (x < 3 || y < 3 || x >= w - 3 || y >= h - 3) 0 else (min(1f, max(0f, dark[i] / top - 0.16f) * 1.15f) * 255).toInt()
        }
    }

    private fun blur(a: FloatArray, w: Int, h: Int, r: Int): FloatArray {
        val across = FloatArray(a.size); val out = FloatArray(a.size); val n = 2 * r + 1f
        for (y in 0 until h) {
            var sum = 0f
            for (x in -r..r) sum += a[y * w + x.coerceIn(0, w - 1)]
            for (x in 0 until w) { across[y * w + x] = sum / n; sum += a[y * w + min(x + r + 1, w - 1)] - a[y * w + max(x - r, 0)] }
        }
        for (x in 0 until w) {
            var sum = 0f
            for (y in -r..r) sum += across[y.coerceIn(0, h - 1) * w + x]
            for (y in 0 until h) { out[y * w + x] = sum / n; sum += across[min(y + r + 1, h - 1) * w + x] - across[max(y - r, 0) * w + x] }
        }
        return out
    }
}
