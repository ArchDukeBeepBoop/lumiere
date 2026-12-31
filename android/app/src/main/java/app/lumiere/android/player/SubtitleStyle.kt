package app.lumiere.android.player

import android.graphics.Typeface
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import app.lumiere.android.Prefs
import app.lumiere.android.R

/** The settings' look for plain subtitles: white, outlined, shadowed, on a dark box, or in semibold italics with a soft shadow. Styled ones keep the look they were made with. */
@OptIn(UnstableApi::class)
object SubtitleStyle {
    private const val SHADOW = 1
    private const val BOX = 2
    const val ITALIC = 3
    /** The italics' own face: the system's are its upright letters leaned over. */
    val italics = FontFamily(Font(R.font.source_sans_semibold_italic, FontWeight.SemiBold, FontStyle.Italic))

    /** How tall the words are, of the picture's height. */
    private fun tall(size: Int, look: Int): Float = listOf(0.045f, 0.056f, 0.068f, 0.08f).getOrElse(size) { 0.056f } * larger(look)

    /** The italics' small letters are lower than the system font's at the same size. */
    fun larger(look: Int): Float = if (look == ITALIC) 1.08f else 1f

    /** [raised] lifts them clear of the TV's transport. */
    fun apply(view: PlayerView, prefs: Prefs, raised: Boolean) {
        view.resizeMode = if (prefs.fillsScreen) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
        val subtitles = view.subtitleView ?: return
        val edge = when (prefs.subtitleStyle) {
            SHADOW, ITALIC -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW
            BOX -> CaptionStyleCompat.EDGE_TYPE_NONE
            else -> CaptionStyleCompat.EDGE_TYPE_OUTLINE
        }
        val behind = if (prefs.subtitleStyle == BOX) Color.Black.copy(alpha = 0.66f) else Color.Transparent
        subtitles.setStyle(CaptionStyleCompat(Color.White.toArgb(), behind.toArgb(), Color.Transparent.toArgb(), edge, Color.Black.toArgb(),
            if (prefs.subtitleStyle == ITALIC) view.resources.getFont(R.font.source_sans_semibold_italic) else Typeface.create("sans-serif-medium", Typeface.NORMAL)))
        subtitles.setApplyEmbeddedStyles(true)
        subtitles.setApplyEmbeddedFontSizes(false)
        subtitles.setFractionalTextSize(tall(prefs.subtitleSize, prefs.subtitleStyle))
        subtitles.setBottomPaddingFraction(if (raised) maxOf(prefs.subtitleLift, 0.30f) else prefs.subtitleLift)
    }

    /** A line in one of the sizes and looks, shown while choosing them. [scale]: how large the picture under it is, beside the screen. */
    @Composable
    fun Sample(size: Int, look: Int, modifier: Modifier, scale: Float = 1f) {
        // A film is watched with the screen on its side.
        val screen = LocalConfiguration.current.let { minOf(it.screenWidthDp, it.screenHeightDp) }.dp
        val height = with(LocalDensity.current) { (screen * tall(size, look) * scale).toSp() }
        Text("This is how subtitles will look.",
            if (look == BOX) modifier.background(Color.Black.copy(alpha = 0.66f)).padding(horizontal = 10.dp, vertical = 4.dp) else modifier,
            style = TextStyle(fontSize = height, lineHeight = height * 1.2f, fontWeight = FontWeight.Medium, color = Color.White, fontFamily = italics.takeIf { look == ITALIC },
                shadow = if (look == BOX) null else Shadow(Color.Black, blurRadius = if (look == SHADOW || look == ITALIC) 10f else 3f)))
    }
}
