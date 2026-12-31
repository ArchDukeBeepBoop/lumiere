package app.lumiere.android.spatial

import android.graphics.RuntimeShader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import app.lumiere.android.R
import com.meta.spatial.toolkit.DpDisplayOptions
import com.meta.spatial.toolkit.PanelStyleOptions
import com.meta.spatial.toolkit.QuadShapeOptions
import com.meta.spatial.toolkit.UIPanelSettings

/** A soft glow in the film's colour behind the screen, as a TV's bias light. It follows the screen's shape and
 * fades to nothing on every side: a round one was cut off above and below, and its steps showed as rings. Settings › Headset › Glow behind the screen. */
object ScreenGlow {
    /** How far past the screen the glow reaches, as a share of its width and height. */
    const val SPREAD_W = 1.7f
    const val SPREAD_H = 2.1f
    /** Its strength at the screen's edge; with the house lights up, [LIT]. */
    const val STRENGTH = 0.3f
    const val LIT = 0.12f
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

    /** How far from the edge of a screen [w] by [h] the glow ends: short of its panel's nearest side. */
    fun reach(w: Float, h: Float): Float = minOf(w * (SPREAD_W - 1f), h * (SPREAD_H - 1f)) / 2f * 0.96f

    /** Its share of [strength] at [t] of the way from the screen's edge (0) to its end (1). [SHADER] has the same. */
    fun falloff(t: Float): Float = (1f - t.coerceIn(0f, 1f)).let { it * it * it }

    /** The noise is under one step of brightness: it hides the steps, which show as rings in a dark place. */
    const val SHADER = """
        uniform float2 size; uniform float2 halfScreen; uniform float reach; uniform float4 tone;
        float noise(float2 p) { return fract(52.9829189 * fract(dot(p, float2(0.06711056, 0.00583715)))); }
        half4 main(float2 at) {
            float2 past = max(abs(at - size * 0.5) - halfScreen, 0.0);
            float left = 1.0 - clamp(length(past) / reach, 0.0, 1.0);
            float a = tone.a * left * left * left;
            if (a <= 0.0) return half4(0.0);
            a = clamp(a + (noise(at) - 0.5) / 255.0, 0.0, 1.0);
            return half4(half3(tone.rgb) * half(a), half(a));
        }
    """

    @Composable
    fun Panel() {
        val c = tone(colour)
        val shader = remember { RuntimeShader(SHADER) }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width / SPREAD_W
            val h = size.height / SPREAD_H
            shader.setFloatUniform("size", size.width, size.height)
            shader.setFloatUniform("halfScreen", w / 2, h / 2)
            shader.setFloatUniform("reach", reach(w, h))
            shader.setFloatUniform("tone", c.red, c.green, c.blue, strength(lit))
            drawRect(ShaderBrush(shader))
        }
    }
}
