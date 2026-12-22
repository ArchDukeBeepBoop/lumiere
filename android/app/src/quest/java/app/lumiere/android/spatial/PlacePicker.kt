package app.lumiere.android.spatial

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols

/**
 * Choosing where a film plays, as Apple TV and NEX offer their
 * environments: a card for each place showing the place itself — the view
 * ahead from its seat, cut from its own 360° picture — rather than a list of
 * names, on three shelves (Place.Group): the plain ones, the rooms with a
 * screen of their own, and the views. Pointed at, a card lifts and shows the
 * place with its lights down, as it will be for the film. Opened from the
 * film's bar; it floats before you over the Theater and goes when you've chosen.
 */
object PlacePicker {
    /** Open now (TheaterStage shows the panel before you while it is). */
    var open by mutableStateOf(false)
    /** What a choice does: set by the stage. */
    var onPick: (Place) -> Unit = {}
    var current: () -> Place = { Place.ROOM }
    /** The panel in the room, and as it is laid out. */
    const val WIDTH_M = 1.2f
    const val HEIGHT_M = 0.96f
    const val WIDTH_DP = 900f
    const val HEIGHT_DP = 720f

    /**
     * Whether the pointer reaches all of the picker: its foot must be above the
     * film's bar, which floats nearer and takes the pointer first. It sat across
     * the picker's lower third, so its last shelf was often out of reach.
     * Degrees under your eye line; pure, so it's tested.
     */
    fun footDownDeg(): Float = down(TheaterStage.PICKER_BELOW_M + HEIGHT_M / 2, TheaterStage.PICKER_M)
    fun barTopDownDeg(): Float = down(TheaterStage.BAR_BELOW_M - FilmBar.WIDTH_M / FilmBar.ASPECT / 2, TheaterStage.BAR_M)
    fun reachable(): Boolean = footDownDeg() + 1.5f <= barTopDownDeg()
    private fun down(below: Float, ahead: Float) = Math.toDegrees(kotlin.math.atan2(below, ahead).toDouble()).toFloat()

    /** A card's corners. */
    const val CARD_DP = 18

    /** The places shelf by shelf, in the shelves' order and each in the places' own. Pure, so it's tested. */
    fun shelves(places: List<Place> = Place.entries): List<Pair<Place.Group, List<Place>>> =
        Place.Group.entries.map { g -> g to places.filter { it.group == g } }.filter { it.second.isNotEmpty() }

    private const val PER_ROW = 3
    /** The shade under a card's words, on its photograph: fixed, as a scrim over a picture is, whatever the palette. */
    private val SCRIM = Color(0xFF05060C)

    @Composable
    fun Panel() {
        val chosen = current()
        Column(Modifier.fillMaxSize().arrive().glass(Glass.PANEL_DP).padding(horizontal = 28.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Where to Watch", Modifier.weight(1f), style = TextStyle(fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Palette.textPrimary))
                CloseKey { open = false }
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                shelves().forEach { (group, places) ->
                    Text(group.label.uppercase(), Modifier.padding(top = 4.dp),
                        style = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp, color = Palette.textSecondary))
                    places.chunked(PER_ROW).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            row.forEach { p -> Card(p, p == chosen, Modifier.weight(1f)) { onPick(p); open = false } }
                            // A short last row keeps its cards the same size.
                            repeat(PER_ROW - row.size) { Box(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }

    /** The middle of a place's picture, ahead from its seat, decoded small (an eighth): a postcard, not 32 MB. */
    private fun postcard(context: android.content.Context, id: Int, stereo: Boolean): ImageBitmap? = runCatching {
        val full = BitmapFactory.decodeResource(context.resources, id, BitmapFactory.Options().apply { inSampleSize = 8 })
        val (x, y, w, h) = postcardCut(full.width, full.height, stereo)
        android.graphics.Bitmap.createBitmap(full, x, y, w, h).asImageBitmap()
    }.getOrNull()

    /**
     * Where a postcard is cut from a picture [w] × [h] pixels: a third of its width, straight ahead,
     * 16:9, about the horizon (x, y, width, height). A pair is two pictures, the left eye's above (Place.stereo):
     * cut from the middle of the whole, a stereo place's card showed one eye's floor over the other's ceiling.
     */
    fun postcardCut(w: Int, h: Int, stereo: Boolean): List<Int> {
        val eye = if (stereo) h / 2 else h
        val cw = w / 3; val ch = (cw * 9 / 16).coerceAtMost(eye)
        return listOf((w - cw) / 2, (eye - ch) / 2, cw, ch)
    }

    @Composable
    private fun Card(place: Place, chosen: Boolean, modifier: Modifier, onClick: () -> Unit) {
        val context = LocalContext.current
        val hover = remember { MutableInteractionSource() }
        val over by hover.collectIsHoveredAsState()
        val lit = remember(place) { place.picture?.let { postcard(context, it, place.stereo) } }
        // Its lights-down picture, read the first time the card is pointed at.
        var dark by remember(place) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(over) {
            val id = place.dark
            if (over && dark == null && id != null)
                dark = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { postcard(context, id, place.stereo) }
        }
        val lift by androidx.compose.animation.core.animateFloatAsState(if (over) 1.04f else 1f, label = "placeLift")
        val down by androidx.compose.animation.core.animateFloatAsState(if (over && dark != null) 1f else 0f, label = "lightsDown")
        val shape = RoundedCornerShape(CARD_DP.dp)
        Box(modifier.aspectRatio(16f / 9f).graphicsLayer { scaleX = lift; scaleY = lift }.clip(shape)
            .background(if (place == Place.ROOM) Palette.surfaceRaised else SCRIM)
            .border(if (chosen) 3.dp else if (over) 2.dp else 0.dp,
                if (chosen) Palette.accent else if (over) Palette.textPrimary.copy(alpha = 0.6f) else Color.Transparent, shape)
            .hoverable(hover).clickable(onClickLabel = place.label, onClick = onClick), contentAlignment = Alignment.BottomStart) {
            lit?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            dark?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = down }) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, SCRIM.copy(alpha = 0.82f)))))
            Column(Modifier.padding(12.dp)) {
                Text(place.label, maxLines = 1, style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary))
                Text(if (over && dark != null) "Lights down, as for the film" else place.blurb, maxLines = 1,
                    style = TextStyle(fontSize = 14.sp, color = Palette.textPrimary.copy(alpha = 0.82f)))
            }
            // Where the film plays now: a tick on the accent, in the card's corner, as Apple marks a chosen environment.
            if (chosen) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(30.dp).background(Palette.accent, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Symbols.check, "Chosen", Modifier.size(18.dp), tint = Palette.onAccent)
            }
        }
    }
}
