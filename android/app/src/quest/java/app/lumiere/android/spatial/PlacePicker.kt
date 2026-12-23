package app.lumiere.android.spatial

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.util.Log
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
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
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Where to Watch: a card for each place, showing the view ahead from its seat, on three shelves (Place.Group). Pointed
 * at, a card shows its place with the lights down. Opened from the film's bar, it goes once you've chosen.
 */
object PlacePicker {
    /** Open now (StagePops shows the panel while it is). */
    var open by mutableStateOf(false)
    /** What a choice does, and the place now; set by the stage. */
    var onPick: (Place) -> Unit = {}
    var current: () -> Place = { Place.ROOM }
    /** The panel in the room, and as it is laid out. */
    const val WIDTH_M = 1.2f
    const val HEIGHT_M = 0.96f
    const val WIDTH_DP = 900f
    const val HEIGHT_DP = 720f
    const val CARD_DP = 18
    private const val PER_ROW = 3

    /** The theater is closing: shut, and its pictures let go. */
    fun close() { open = false; onPick = {}; current = { Place.ROOM }; cards.clear() }

    /** The places shelf by shelf, each shelf in the places' own order. */
    fun shelves(places: List<Place> = Place.entries): List<Pair<Place.Group, List<Place>>> =
        Place.Group.entries.map { g -> g to places.filter { it.group == g } }.filter { it.second.isNotEmpty() }

    /** The shade under a card's words: on a photograph, so the same in every palette. */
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

    /** The cards' pictures by drawable, kept while the theater is open. */
    private val cards = ConcurrentHashMap<Int, ImageBitmap>()
    /** Two at a time: a film may be playing meanwhile. */
    private val decoding = Dispatchers.IO.limitedParallelism(2)
    /** Half the picture's own pixels: about 680 across, for a card drawn some 490 wide. */
    private const val SAMPLE = 2

    /** A place's card, decoded off the main thread and only where it's cut from: the whole picture is 64 MB. */
    private suspend fun postcard(context: Context, id: Int, stereo: Boolean): ImageBitmap? = cards[id] ?: withContext(decoding) {
        runCatching {
            context.resources.openRawResource(id).use { stream ->
                val decoder = BitmapRegionDecoder.newInstance(stream) ?: return@use null
                try {
                    val (x, y, w, h) = postcardCut(decoder.width, decoder.height, stereo)
                    decoder.decodeRegion(Rect(x, y, x + w, y + h), BitmapFactory.Options().apply { inSampleSize = SAMPLE })?.asImageBitmap()
                } finally { decoder.recycle() }
            }
        }.onFailure { Log.w("Lumiere", "a place's card", it) }.getOrNull()?.also { cards[id] = it }
    }

    /**
     * Where a card is cut from a picture [w] by [h] pixels: a third of its width, straight ahead, 16:9, about the
     * horizon (x, y, width, height). A [stereo] picture is two, the left eye's above, so it's cut from the upper one.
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
        var lit by remember(place) { mutableStateOf(place.picture?.let { cards[it] }) }
        LaunchedEffect(place) { place.picture?.let { id -> if (lit == null) lit = postcard(context, id, place.stereo) } }
        // Its lights-down picture, read the first time the card is pointed at.
        var dark by remember(place) { mutableStateOf(place.dark?.let { cards[it] }) }
        LaunchedEffect(over) { place.dark?.let { id -> if (over && dark == null) dark = postcard(context, id, place.stereo) } }
        val lift by animateFloatAsState(if (over) 1.04f else 1f, label = "placeLift")
        val down by animateFloatAsState(if (over && dark != null) 1f else 0f, label = "lightsDown")
        val shape = RoundedCornerShape(CARD_DP.dp)
        Box(modifier.aspectRatio(16f / 9f).graphicsLayer { scaleX = lift; scaleY = lift }.clip(shape)
            .background(if (place == Place.ROOM) Palette.surfaceRaised else SCRIM)
            .border(if (chosen) 3.dp else if (over) 2.dp else 0.dp,
                if (chosen) Palette.accent else if (over) Palette.textPrimary.copy(alpha = 0.6f) else Color.Transparent, shape)
            .hoverable(hover).touched().clickable(onClickLabel = place.label) { if (Press.counts()) onClick() }, contentAlignment = Alignment.BottomStart) {
            lit?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            dark?.let { Image(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().graphicsLayer { alpha = down }) }
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, SCRIM.copy(alpha = 0.82f)))))
            Column(Modifier.padding(12.dp)) {
                Text(place.label, maxLines = 1, style = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary))
                Text(if (over && dark != null) "Lights down, as for the film" else place.blurb, maxLines = 1,
                    style = TextStyle(fontSize = 14.sp, color = Palette.textPrimary.copy(alpha = 0.82f)))
            }
            if (chosen) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(30.dp).background(Palette.accent, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(Symbols.check, "Chosen", Modifier.size(18.dp), tint = Palette.onAccent)
            }
        }
    }
}
