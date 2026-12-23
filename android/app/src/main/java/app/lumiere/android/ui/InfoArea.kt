package app.lumiere.android.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.Flavor
import app.lumiere.android.Motion
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import kotlinx.coroutines.delay

/**
 * What the chosen card is, across the top of a page: its picture at the right, its name, facts and story at the left. With a
 * [name] it is a library or a genre so called, and [item] only pictures it.
 */
@Composable
fun InfoArea(item: Item?, server: Server, modifier: Modifier, name: String? = null) {
    // In the headset the card pointed at is lifted out of the page, and picture enough.
    if (Flavor.quest) Box(modifier.background(Palette.canvas.copy(alpha = 0.9f))) { Words(item, name) }
    else Box(modifier.background(Palette.canvas)) {
        Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.6f).fillMaxHeight()) {
            Crossfade(item?.let { imageFor(it, server, CardShape.Wide, 1280) }, animationSpec = tween(Motion.ms(400)), label = "picture") {
                if (it != null) Cover(it, null, Modifier.fillMaxSize())
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Palette.canvas, 0.3f to Palette.canvas.copy(alpha = 0.55f), 0.6f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Palette.canvas)))
        }
        Words(item, name)
    }
}

@Composable
private fun BoxScope.Words(item: Item?, name: String?) {
    Column(Modifier.align(Alignment.BottomStart).padding(start = TvSpace.margin, bottom = 10.dp).widthIn(max = 460.dp), Arrangement.spacedBy(4.dp)) {
        Text(name ?: item?.heading.orEmpty(), style = TvType.strip, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (name != null || item == null) return@Column
        Text(listOfNotNull(item.episodeLine ?: item.year?.toString(), item.officialRating, item.length, item.genres.firstOrNull()).joinToString(" · "),
            style = TvType.meta, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.overview?.let { Text(it, style = TvType.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** [chosen] as this list has it now: it may have been edited or watched since the remote came to it. */
fun List<Item>.now(chosen: Item?): Item? = chosen?.let { was -> firstOrNull { it.id == was.id } ?: was }

private class Told(val item: Item?, val name: String?)

/**
 * [InfoArea] over the top of a page while [shown], fading where it stands, so that the page under it never changes size. It
 * tells of a card once the remote has rested there: sweeping along a row would load every picture on the way.
 */
@Composable
fun StripOverlay(item: Item?, server: Server, modifier: Modifier, shown: Boolean = item != null, name: String? = null) {
    val tells = shown && (item != null || name != null)
    var told by remember { mutableStateOf(if (tells) Told(item, name) else null) }
    LaunchedEffect(item, name, tells) {
        if (tells && (told?.item != item || told?.name != name)) delay(300)
        told = if (tells) Told(item, name) else null
    }
    // It fades out with what it last told.
    var last by remember { mutableStateOf(told) }
    LaunchedEffect(told) { told?.let { last = it } }
    val alpha = animateFloatAsState(if (told != null) 1f else 0f, tween(Motion.ms(250)), label = "strip")
    val there by remember { derivedStateOf { alpha.value > 0f } }
    last?.takeIf { there }?.let { InfoArea(it.item, server, modifier.graphicsLayer { this.alpha = alpha.value }, it.name) }
}
