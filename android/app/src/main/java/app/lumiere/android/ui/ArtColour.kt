package app.lumiere.android.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** A title's colour, from a tiny copy of its picture: for the headset's ground and the light in its theater. */
object ArtColour {
    data class Rgb(val r: Float, val g: Float, val b: Float)

    /** The last 64 asked for. */
    private val known = object : LinkedHashMap<String, Rgb>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Rgb>) = size > 64
    }

    /** The average of [pixels] (ARGB), those near black or white left out. Null when that is all of them. */
    fun average(pixels: IntArray): Rgb? {
        var r = 0L; var g = 0L; var b = 0L; var n = 0
        for (p in pixels) {
            val red = p shr 16 and 0xFF
            val green = p shr 8 and 0xFF
            val blue = p and 0xFF
            if (maxOf(red, green, blue) < 24 || minOf(red, green, blue) > 232) continue
            r += red; g += green; b += blue; n++
        }
        return if (n == 0) null else Rgb(r / (255f * n), g / (255f * n), b / (255f * n))
    }

    /** The colour of the picture at [url], or null when it didn't come. Waits for the network: never on the main thread. */
    fun read(http: OkHttpClient, url: String): Rgb? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { answer -> answer.body?.byteStream()?.let(BitmapFactory::decodeStream) }
            ?.let { bitmap -> average(bitmap.pixels()).also { bitmap.recycle() } }
    }.getOrNull()

    /** [item]'s colour, from its backdrop or its poster. */
    suspend fun of(server: Server, item: Item): Rgb? {
        synchronized(known) { known[item.id] }?.let { return it }
        val kind = if (item.backdropTag != null) "Backdrop" else "Primary"
        val colour = withContext(Dispatchers.IO) { read(server.http, server.imageUrl(item.id, kind, item.backdropTag ?: item.primaryTag, 64)) }
        // One that did not come may the next time.
        if (colour != null) synchronized(known) { known[item.id] = colour }
        return colour
    }
}

internal fun Bitmap.pixels() = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
