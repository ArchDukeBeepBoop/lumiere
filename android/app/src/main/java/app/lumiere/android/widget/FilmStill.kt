package app.lumiere.android.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.createBitmap
import androidx.core.graphics.drawable.toBitmap
import app.lumiere.android.Artwork
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Stock
import app.lumiere.android.ui.imageFor
import coil.request.ImageRequest

/** Home's film frame as one picture, for the widget: Android's home screen draws no Compose. The still between its sprocket holes, and how far in you are. */
internal object FilmStill {
    const val WIDTH = 400
    const val HEIGHT = 284
    private const val EDGE = 30

    suspend fun of(context: Context, server: Server, item: Item): Bitmap {
        val still = imageFor(item, server, CardShape.Wide, WIDTH)?.let { url ->
            val ask = ImageRequest.Builder(context).data(url).size(WIDTH, HEIGHT - 2 * EDGE).allowHardware(false).build()
            Artwork.loader(context, server, tv = false).execute(ask).drawable?.toBitmap()
        }
        return draw(still, item.progress ?: 0f)
    }

    private fun draw(still: Bitmap?, progress: Float): Bitmap = createBitmap(WIDTH, HEIGHT).also { frame ->
        val canvas = Canvas(frame)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        fun box(l: Float, t: Float, r: Float, b: Float, corner: Float, colour: Int) = canvas.drawRoundRect(RectF(l, t, r, b), corner, corner, paint.apply { color = colour })
        val (width, height) = WIDTH.toFloat() to HEIGHT.toFloat()
        box(0f, 0f, width, height, 10f, Stock.filmBase.toArgb())
        for (x in 12..WIDTH - 28 step 32) for (y in listOf(8, HEIGHT - EDGE + 8)) box(x.toFloat(), y.toFloat(), x + 16f, y + 14f, 3f, Stock.filmHole.toArgb())
        val window = Rect(0, EDGE, WIDTH, HEIGHT - EDGE)
        if (still == null) box(0f, EDGE.toFloat(), width, height - EDGE, 0f, Palette.surfaceRaised.toArgb())
        else canvas.drawBitmap(still, middle(still.width, still.height, window.width(), window.height()), window, paint)
        val line = height - EDGE - 8
        box(0f, line, width, height - EDGE, 0f, Palette.overPage.toArgb())
        box(0f, line, width * progress.coerceIn(0f, 1f), height - EDGE, 0f, Palette.accent.toArgb())
    }

    /** The middle of a picture, in the window's shape. */
    private fun middle(width: Int, height: Int, across: Int, down: Int): Rect {
        val shown = minOf(width.toFloat() / across, height.toFloat() / down)
        val (w, h) = (across * shown).toInt() to (down * shown).toInt()
        return Rect((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
    }
}
