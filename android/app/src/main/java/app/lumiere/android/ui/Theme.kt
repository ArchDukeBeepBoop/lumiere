package app.lumiere.android.ui

import android.content.Context
import android.os.Build
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.Flavor
import app.lumiere.android.Prefs

/**
 * The private room's colours, as on the Mac: each one's own brightness, a shade darker and faintly cool. The accent goes grey
 * with the rest, so a glance tells which space is open.
 */
object RoomTheme {
    var isOn by mutableStateOf(false)
    /** The room is open, whatever it is drawn in. */
    var inside by mutableStateOf(false)
    /** Covers blurred in lists while the room is open. */
    var blursCovers by mutableStateOf(false)

    fun map(argb: Long): Color {
        if (!isOn) return Color(argb)
        val r = (argb shr 16 and 0xFF).toDouble(); val g = (argb shr 8 and 0xFF).toDouble(); val b = (argb and 0xFF).toDouble()
        val y = (0.2126 * r + 0.7152 * g + 0.0722 * b) * 0.88
        fun c(v: Double) = v.coerceIn(0.0, 255.0).toInt()
        return Color(c(y - 2), c(y), c(y + 6))
    }
}

/** The phone's own accent in place of the app's: Settings' "Colours from my wallpaper", from Android 12. */
object MaterialYou {
    var accent by mutableStateOf<Color?>(null)

    fun follow(context: Context, on: Boolean) {
        accent = if (on && Flavor.phone && Build.VERSION.SDK_INT >= 31) Color(context.getColor(android.R.color.system_accent1_200)) else null
    }
}

/** From 10 pm the accent is softer and the menus are dimmed. Set each hour by the app. */
object Night {
    var on by mutableStateOf(false)
}

/** The colours a page is made of. */
internal class Ground(
    val canvas: Long, val chrome: Long, val surface: Long, val surfaceRaised: Long, val border: Long, val chosen: Long,
    val textPrimary: Long, val textSecondary: Long, val textMuted: Long,
)

// A TV's greys are a step brighter than the headset's: a projector softens low contrast first.
private val warmWords = if (Flavor.tv) 0xFFC6C0B7 to 0xFFA19A90 else 0xFFB4ADA3 to 0xFF8C857B

/** Warm black, as in a cinema, and how Lumiere comes: the Mac's CinemaTheme. */
private val warm = Ground(0xFF121110, 0xFF181715, 0xFF211F1C, 0xFF2C2925, 0xFF3A3631, 0xFF4F4A43, 0xFFF4F1EC, warmWords.first, warmWords.second)

/** Black to the page's edges, for an OLED: the Mac's BlackTheme. */
private val black = Ground(0xFF000000, 0xFF000000, 0xFF121110, 0xFF1D1B18, 0xFF2B2825, 0xFF3F3B36, 0xFFF4F1EC, warmWords.first, warmWords.second)

/** The blue it was. A phone's is all but black. */
private val navy = if (Flavor.phone) Ground(0xFF0B0D1C, 0xFF111428, 0xFF191C33, 0xFF262A47, 0xFF343957, 0xFF3D4266, 0xFFFFFFFF, 0xFFA6A9C2, 0xFF71758F)
    else Ground(0xFF13162A, 0xFF191C33, 0xFF21253F, 0xFF2D3150, 0xFF2A2E4A, 0xFF3D4266, 0xFFF3F4FA, if (Flavor.tv) 0xFFBEC1D5 else 0xFFADB0C6, if (Flavor.tv) 0xFF9195AF else 0xFF7A7E9A)

/** The background and the accent chosen in Settings › Look, as on the Mac. */
object Look {
    private var prefs by mutableStateOf<Prefs?>(null)
    /** Before anything is drawn, so that nothing is seen changing colour. */
    fun by(prefs: Prefs) { this.prefs = prefs }

    private val grounds = listOf(warm, black, navy)
    /** A projector's lamp first; the second is what it was. Each as it is on a dark ground, then softer for the night. */
    private val accents = listOf(0xFFF0B25C to 0xFFCB9550, 0xFF9296FF to 0xFF7A7FD6, 0xFFC9A227 to 0xFFAB8A24, 0xFF3D9BFF to 0xFF3A84D6, 0xFFB57CF0 to 0xFF9A6BCB,
        0xFFFF6FA5 to 0xFFD8618D, 0xFFFF6B5E to 0xFFD85D52, 0xFFFF9F2E to 0xFFD88A30, 0xFF4CD27A to 0xFF43B069, 0xFFAEAEB2 to 0xFF949498)

    private val choice get() = prefs?.background ?: 0
    /** The private room is the blue in grey, but black stays black: nothing lights up at the page's edges. */
    private val ground get() = if (RoomTheme.isOn && choice != 1) navy else grounds.getOrElse(choice) { warm }
    internal fun of(colour: Ground.() -> Long): Color = colour(ground).let { if (it == 0xFF000000) Color.Black else RoomTheme.map(it) }
    val accent: Color get() = accents.getOrElse(if (RoomTheme.isOn) 1 else prefs?.accent ?: 0) { accents.first() }.let { RoomTheme.map(if (Night.on) it.second else it.first) }
}

/** The colours by what they are for. A page never asks which background was chosen. */
object Palette {
    val canvas get() = Look.of { canvas }
    val chrome get() = Look.of { chrome }
    val surface get() = Look.of { surface }
    val surfaceRaised get() = Look.of { surfaceRaised }
    val border get() = Look.of { border }
    /** The chosen one of a few side by side. */
    val chosen get() = Look.of { chosen }
    val textPrimary get() = Look.of { textPrimary }
    val textSecondary get() = Look.of { textSecondary }
    val textMuted get() = Look.of { textMuted }
    val accent get() = MaterialYou.accent?.takeIf { !RoomTheme.isOn } ?: Look.accent
    val onAccent = Color(0xFF121110)
    /** For what destroys something, and for what went wrong. Red in the room too. */
    val danger get() = Color(0xFFFF6961)
    /** What is laid over a picture for Settings' picture tone: nothing, warmer or cooler. */
    fun tone(choice: Int) = when (choice) { 1 -> Color(0x14FF8A00); 2 -> Color(0x1200A0FF); else -> Color.Transparent }
    /** Buttons and menus over a film, in a grey that lends its picture no colour. */
    val overFilm = Color(0xC72A2A2E)
    val menuOverFilm = Color(0xF51F1F23)
    /** What a page is darkened with where words are written straight over it, so that its own don't run into them. */
    val overPage = Color(0xDB000000)
    /** Laid over the whole window at night (Night). */
    val atNight = Color(0x59000000)
    /** The private room's damask, the Mac's own: see-through, so that it is a tone above whatever it is on. */
    val damask = Color(0x2B8A52A5)
    /** A page's own ground. Clear in the headset, where one ground lies behind every page (QuestBackdrop). */
    val ground get() = if (Flavor.quest) Color.Transparent else canvas
}

/** What tells one thing from another at a glance: a row's tile, a notice's icon, a switch that is on. */
object Tint {
    val green = Color(0xFF30D158)
    val orange = Color(0xFFFF9F0A)
    val blue = Color(0xFF0A84FF)
    val purple = Color(0xFFBF5AF2)
    val indigo = Color(0xFF5E5CE6)
    val teal = Color(0xFF30B0C7)
    val sky = Color(0xFF64D2FF)
    val pink = Color(0xFFFF375F)
    val grey = Color(0xFF8E8E93)
    val slate = Color(0xFF636366)
}

/** A phone's layout, or a TV's, which the headset's window takes too for its big targets. */
data class FormFactor(val isTv: Boolean) {
    val gutter get() = if (isTv) TvSpace.margin else 16.dp
    val posterWidth get() = if (isTv) 150 else 112
    val wideWidth get() = if (isTv) 280 else 220
}

val LocalFormFactor = staticCompositionLocalOf { FormFactor(isTv = !Flavor.phone) }

/** Gives every colour a control can ask for. One left out is drawn in Android's own brown-grey, and words with none in black. */
@Composable
fun LumiereTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Palette.accent, onPrimary = Palette.onAccent, primaryContainer = Palette.surfaceRaised, onPrimaryContainer = Palette.textPrimary,
        secondary = Palette.accent, onSecondary = Palette.onAccent, secondaryContainer = Palette.surfaceRaised, onSecondaryContainer = Palette.textPrimary,
        tertiary = Palette.accent, onTertiary = Palette.onAccent, tertiaryContainer = Palette.surfaceRaised, onTertiaryContainer = Palette.textPrimary,
        background = Palette.canvas, onBackground = Palette.textPrimary, surface = Palette.surface, onSurface = Palette.textPrimary,
        surfaceVariant = Palette.surfaceRaised, onSurfaceVariant = Palette.textSecondary, surfaceTint = Palette.accent,
        surfaceDim = Palette.canvas, surfaceBright = Palette.surfaceRaised, surfaceContainerLowest = Palette.canvas, surfaceContainerLow = Palette.chrome,
        surfaceContainer = Palette.surface, surfaceContainerHigh = Palette.surface, surfaceContainerHighest = Palette.surfaceRaised,
        outline = Palette.border, outlineVariant = Palette.border, error = Palette.danger, onError = Palette.onAccent,
    )
    // The styles without a colour take that of what they are on. bodyLarge and labelLarge must: they are what a button's words start from.
    val type = Typography(
        headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Palette.textPrimary),
        headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
        bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary),
        titleMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary),
        bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, color = Palette.textSecondary),
        bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp, color = Palette.textSecondary),
        labelMedium = TextStyle(fontSize = 12.sp, color = Palette.textMuted),
    )
    MaterialTheme(colors, typography = type) { CompositionLocalProvider(LocalContentColor provides Palette.textPrimary, content = content) }
}

/** What the library cards are printed on and made of (`ui/cards`), the Mac's own. The same on every background: paper is paper. */
object Stock {
    val label = Color(0xFFE6DDCB)
    val onLabel = Color(0xFF25211C)
    val onLabelSoft = Color(0xFF4F483E)
    val tapeShell = Color(0xFF1B1A19)
    val tapeWindow = Color(0xFF0C0B0A)
    val tapeWound = Color(0xFF3F372F)
    val brass = Color(0xFFB08D4F)
    val pencil = Color(0xFF9DB9D9)
    val peg = Color(0xFFC9C5BE)
    val filmBase = Color(0xFF0C0B0A)
    val filmHole = Color(0xFFADA594)
    val vinyl = Color(0xFF29292B)
    /** The arm of the record player, and what it turns on. */
    val arm = Color(0xFFD6D2CB)
    val armFoot = Color(0xFF8D8A85)
    /** What a song with no cover is shown on a tone of. */
    val sleeve = Color(0xFF3A342E)
}
