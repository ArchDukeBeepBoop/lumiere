package app.lumiere.android.ui

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import app.lumiere.android.AppState
import app.lumiere.android.Prefs
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * A damask: a bud and four leaves in a trellis, half-dropped like the woven kind. Worked out rather than a picture, as on the
 * Mac (DamaskPattern.swift), so that one small tile repeats without a seam.
 */
internal object DamaskPattern {
    const val WIDTH = 192
    const val HEIGHT = 308

    /** How much thread shows at a point of the tile, 0 to 1. */
    fun thread(x: Double, y: Double): Double {
        val across = x / WIDTH; val down = y / HEIGHT
        val bud = listOf(0.0, 0.5).maxOf { drop ->
            val cx = across + drop; val cy = down + drop
            motif((cx - floor(cx) - 0.5) * 0.20, (cy - floor(cy) - 0.5) * 0.32)
        }
        val trellis = abs(cos(across * 4 * PI) + cos(down * 4 * PI))
        return maxOf(bud, step(0.085, 0.045, trellis) * 0.75).coerceAtMost(1.0)
    }

    private fun motif(x: Double, y: Double): Double {
        val soft = 0.0010
        val r = sqrt(x * x + y * y); val petals = cos(atan2(x, y) * 6)
        var on = step(0.030 + 0.013 * petals + soft, 0.030 + 0.013 * petals - soft, r) - step(0.010 + soft, 0.010 - soft, r) * 0.9 -
            step(0.004, 0.002, abs(r - 0.018 - 0.004 * petals)) * 0.8
        for (side in listOf(-1.0, 1.0)) {
            for (end in listOf(-1.0, 1.0)) {
                val lx = x * side - 0.034; val ly = y * end - 0.050
                val over = lx * cos(0.62) - ly * sin(0.62); val along = lx * sin(0.62) + ly * cos(0.62)
                val edge = 0.0135 * (1 - (along / 0.036) * (along / 0.036))
                if (edge > 0) on = maxOf(on, step(edge + soft, edge - soft, abs(over + 0.006 * sin(along * 60))) * if (abs(over) < 0.0011) 0.25 else 1.0)
            }
            val drop = y * side - 0.078
            on = maxOf(on, step(0.0105, 0.0085, sqrt(x * x + drop * drop * 0.35)))
        }
        return maxOf(0.0, on)
    }

    private fun step(from: Double, to: Double, value: Double): Double = ((value - from) / (to - from)).coerceIn(0.0, 1.0).let { it * it * (3 - 2 * it) }
}

/** The one tile, white threads on nothing, made the first time the room is opened. */
private object Damask {
    var tile by mutableStateOf<Bitmap?>(null)

    suspend fun make() {
        if (tile != null) return
        tile = withContext(Dispatchers.Default) {
            val pixels = IntArray(DamaskPattern.WIDTH * DamaskPattern.HEIGHT) { at ->
                val on = DamaskPattern.thread(at % DamaskPattern.WIDTH + 0.5, at / DamaskPattern.WIDTH + 0.5)
                ((on * 255).toInt() shl 24) or 0xFFFFFF
            }
            Bitmap.createBitmap(pixels, DamaskPattern.WIDTH, DamaskPattern.HEIGHT, Bitmap.Config.ARGB_8888)
        }
    }
}

/** The ground of a page: the background, and in the private room damask on it, a tone above. It never moves. */
@Composable
fun Modifier.pageGround(): Modifier {
    val plain = background(Palette.ground)
    if (!RoomTheme.inside || !Prefs.of(LocalContext.current).roomDamask) return plain
    LaunchedEffect(Unit) { Damask.make() }
    val tile = Damask.tile ?: return plain
    val brush = remember(tile) { ShaderBrush(ImageShader(tile.asImageBitmap(), TileMode.Repeated, TileMode.Repeated)) }
    val density = LocalDensity.current.density
    val thread = Palette.damask
    return plain.drawBehind {
        // The tile is measured in points, and drawn at the size it has on the Mac.
        scale(density, density, Offset.Zero) {
            drawRect(brush, size = size / density, colorFilter = ColorFilter.tint(thread))
        }
    }
}

/** How much of its regular height Home's spotlight has: less in the private room. */
internal val AppState.heroShare: Float get() = if (roomOpen) settings.roomBackdrop / 100f else 1f
