package app.lumiere.android.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.lumiere.android.Flavor
import app.lumiere.android.Motion
import app.lumiere.android.OpenApp
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The ground behind every page of the headset's window: the app's midnight, with a broad glow at the top left and a deeper
 * one at the bottom right. The glow takes its colour from what is on the page (GlowOrder), and eases from one to the next.
 */
@Composable
fun Modifier.questGround(): Modifier {
    val glow by animateColorAsState(
        GlowOrder.of(QuestGround.pointed, QuestGround.section, QuestGround.tint, Palette.accent),
        tween(Motion.ms(900)), label = "glow")
    val canvas = Palette.canvas
    return drawBehind {
        drawRect(canvas)
        drawRect(Brush.radialGradient(listOf(glow.copy(alpha = 0.34f), Color.Transparent), center = Offset(0f, 0f), radius = size.maxDimension * 0.9f))
        drawRect(Brush.radialGradient(listOf(glow.copy(red = glow.red * 0.8f, green = glow.green * 0.45f).copy(alpha = 0.28f), Color.Transparent),
            center = Offset(size.width, size.height), radius = size.maxDimension))
    }
}

/** Whose colour the glow has: the card pointed at, else the section's, else the title's, else the app's own. */
object GlowOrder {
    fun <C> of(pointed: C?, section: C?, tint: C?, fallback: C): C = pointed ?: section ?: tint ?: fallback
}

/** The colour the Quest's ground leans to: Home's spotlight title's, from its artwork. */
object QuestGround {
    var tint by mutableStateOf<Color?>(null)
    /** The card pointed at, once the pointer has rested on it (the Mac's Home follows a hovered card the same way). */
    var pointed by mutableStateOf<Color?>(null)

    private var settling: Job? = null
    private val scope by lazy { MainScope() }

    /** The glow follows [item] once the pointer has rested on it, so that a sweep along a row doesn't flick through every colour. Settings can turn it off. */
    fun point(item: Item?) {
        settling?.cancel()
        val state = OpenApp.state
        val server = state?.server
        if (item == null || server == null || !Flavor.quest || !state.settings.questGlowFollows) { if (item == null) pointed = null; return }
        settling = scope.launch {
            delay(SETTLE_MS)
            ArtColour.of(server, item)?.let { pointed = glowOf(it) }
        }
    }
    const val SETTLE_MS = 280L

    /** A section's own colour while its page is open (the rail sets it): Movies warm, TV Shows cool. */
    var section by mutableStateOf<Color?>(null)

    /** The colour of each section of the rail; null where the page's title colours it instead. */
    fun sectionColour(label: String?): Color? = when (label) {
        "Immersive" -> Color(0.40f, 0.95f, 0.85f)
        "Music" -> Color(1f, 0.40f, 0.62f)
        "Favourites" -> Color(1f, 0.84f, 0.35f)
        else -> null
    }

    /** A title's colour as a glow: at full strength, so a dark poster still colours rather than greys. */
    fun glowOf(c: ArtColour.Rgb): Color {
        val peak = maxOf(c.r, c.g, c.b).coerceAtLeast(1e-3f)
        return Color(c.r / peak, c.g / peak, c.b / peak)
    }
}

/** The spotlight's picture as a framed card, on the Quest's colour ground: lit and tipped where you point. */
@Composable
internal fun HeroArt(item: Item, server: Server, modifier: Modifier) {
    var aim by remember { mutableStateOf(Offset.Zero) }
    val x by animateFloatAsState(aim.x, spring(stiffness = 200f), label = "heroX")
    val y by animateFloatAsState(aim.y, spring(stiffness = 200f), label = "heroY")
    val density = LocalDensity.current
    Crossfade(item, modifier.aspectRatio(16f / 9f), animationSpec = tween(Motion.ms(500)), label = "heroArt") { shown ->
        Box(Modifier.fillMaxSize()
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val e = awaitPointerEvent()
                        val p = e.changes.firstOrNull()?.position ?: continue
                        aim = if (e.type == PointerEventType.Exit) Offset.Zero
                            else CardTilt.aim(p.x, p.y, size.width.toFloat(), size.height.toFloat())
                    }
                }
            }
            .graphicsLayer {
                rotationY = x * CardTilt.DEGREES * 0.8f; rotationX = -y * CardTilt.DEGREES * 0.8f
                cameraDistance = 14f * density.density
                shadowElevation = with(density) { 28.dp.toPx() }
                shape = RoundedCornerShape(22.dp); clip = true
            }
            .background(Palette.surface)) {
            // A window onto the scene rather than a print: the picture sits deeper than its frame,
            // so it slides the other way as the frame tips, as the posters in Meta's TV app do.
            Cover(imageFor(shown, server, CardShape.Wide, 1200), shown.name, large = true,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    scaleX = 1.12f; scaleY = 1.12f
                    translationX = -x * size.width * 0.05f; translationY = -y * size.height * 0.05f
                })
            // The light where you point, and a bright rim along the edge that faces it.
            Box(Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset((x + 1) / 2 * size.width, (y + 1) / 2 * size.height), radius = size.maxDimension * 0.6f))
                drawRect(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f * (abs(x) + abs(y)).coerceAtMost(1f)), Color.Transparent),
                    start = Offset((x + 1) / 2 * size.width, (y + 1) / 2 * size.height), end = Offset(size.width / 2, size.height / 2)))
            })
        }
    }
}
