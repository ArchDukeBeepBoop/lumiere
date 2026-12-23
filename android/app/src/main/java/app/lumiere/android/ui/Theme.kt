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

/**
 * The private room's colours, as on the Mac: each one's own brightness, a shade darker and faintly cool. The accent goes grey
 * with the rest, so a glance tells which space is open.
 */
object RoomTheme {
    var isOn by mutableStateOf(false)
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

/** From 10 pm the accent is a softer periwinkle and the menus are dimmed. Set each hour by the app. */
object Night {
    var on by mutableStateOf(false)
}

/** The Mac's dark palette. A phone's ground is a deeper navy, all but black for an OLED. */
object Palette {
    private fun shade(tv: Long, phone: Long) = RoomTheme.map(if (Flavor.phone) phone else tv)

    val canvas get() = shade(0xFF13162A, phone = 0xFF0B0D1C)
    val chrome get() = shade(0xFF191C33, phone = 0xFF111428)
    val surface get() = shade(0xFF21253F, phone = 0xFF191C33)
    val surfaceRaised get() = shade(0xFF2D3150, phone = 0xFF262A47)
    val border get() = shade(0xFF2A2E4A, phone = 0xFF343957)
    /** The chosen one of a few side by side. */
    val chosen get() = RoomTheme.map(0xFF3D4266)
    val textPrimary get() = shade(0xFFF3F4FA, phone = 0xFFFFFFFF)
    // The TV's greys are a step brighter than the Quest's: a projector softens low contrast first.
    val textSecondary get() = shade(if (Flavor.tv) 0xFFBEC1D5 else 0xFFADB0C6, phone = 0xFFA6A9C2)
    val textMuted get() = shade(if (Flavor.tv) 0xFF9195AF else 0xFF7A7E9A, phone = 0xFF71758F)
    val accent get() = MaterialYou.accent?.takeIf { !RoomTheme.isOn } ?: RoomTheme.map(if (Night.on) 0xFF7A7FD6 else 0xFF9296FF)
    val onAccent get() = RoomTheme.map(0xFF13162A)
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
