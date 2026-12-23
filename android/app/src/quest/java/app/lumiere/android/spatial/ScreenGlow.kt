package app.lumiere.android.spatial

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import app.lumiere.android.R
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.PanelStyleOptions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.UIPanelSettings

/** A soft glow in the film's colour behind the screen, as a TV's bias light. Settings › Headset › Glow behind the screen. */
object ScreenGlow {
    /** How far past the screen the glow reaches, as a share of its width and height. */
    const val SPREAD_W = 1.7f
    const val SPREAD_H = 2.1f
    /** Its strength at the middle; with the house lights up, [LIT]. */
    const val STRENGTH = 0.55f
    const val LIT = 0.2f
    /** Behind the screen (you are toward -Z in its frame). */
    const val BEHIND_M = 0.04f

    /** Set by the theater from Settings. */
    var enabled: () -> Boolean = { true }

    /** The film's colour, once fetched. */
    var colour by mutableStateOf<FilmLight.Rgb?>(null)
    var lit by mutableStateOf(false)

    /** The glow's size for a screen [w] by [h] metres. */
    fun size(w: Float, h: Float): Pair<Float, Float> = w * SPREAD_W to h * SPREAD_H

    fun strength(lit: Boolean): Float = if (lit) LIT else STRENGTH

    /** The film's colour at full brightness, so a dark film still glows; a soft white until it's known. */
    fun tone(c: FilmLight.Rgb?): Color {
        if (c == null) return Color(0.85f, 0.88f, 1f)
        val peak = maxOf(c.r, c.g, c.b).coerceAtLeast(1e-3f)
        return Color(c.r / peak, c.g / peak, c.b / peak)
    }

    fun settings(w: Float, h: Float): UIPanelSettings {
        val (gw, gh) = size(w, h)
        return UIPanelSettings(
            shape = QuadShapeOptions(width = gw, height = gh),
            display = DpDisplayOptions(width = 480f, height = 480f * gh / gw),
            style = PanelStyleOptions(themeResourceId = R.style.LumiereClearPanel),
        )
    }

    @Composable
    fun Panel() {
        val c = tone(colour).copy(alpha = strength(lit))
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.radialGradient(0f to c, 0.45f to c.copy(alpha = c.alpha * 0.6f), 1f to Color.Transparent,
                center = Offset(size.width / 2, size.height / 2), radius = maxOf(size.width, size.height) / 2), size = size)
        }
    }
}
