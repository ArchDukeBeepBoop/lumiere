package app.lumiere.android.ui

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.Flavor
import app.lumiere.android.Prefs
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.api.incomplete
import coil.compose.AsyncImage

/** A card's actions, on a long press or the remote's Menu button. */
val LocalCardMenu = staticCompositionLocalOf<((Item) -> Unit)?> { null }

/** Portrait for films and shows, wide for episodes and what is in progress. */
enum class CardShape(val ratio: Float) { Poster(2f / 3f), Wide(16f / 9f) }

/** A title in a list or a grid: its picture, its name, and [line] under it. [fill]: as wide as its column. */
@Composable
fun ItemCard(item: Item, server: Server, shape: CardShape, onFocus: (Item) -> Unit = {}, fill: Boolean = false, badge: String? = null,
             line: String = item.episodeLine ?: item.year?.toString().orEmpty(), onClick: () -> Unit) {
    Chosen(if (fill) Modifier.fillMaxWidth() else Modifier.width(cardWidth(shape, LocalFormFactor.current).dp)) { names ->
        CardPicture(item, server, shape, { onFocus(item) }, badge, onClick = onClick)
        // Clear of the picture as it rises.
        Spacer(Modifier.height(if (LocalFormFactor.current.isTv) 14.dp else 6.dp))
        Text(if (names) item.heading else "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val rated = item.communityRating?.takeIf { it > 0 && names && Prefs.of(LocalContext.current).ratingsOnCards }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Text(if (names) line else "", Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            rated?.let { Text(stars(it), Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium, color = Palette.textSecondary, maxLines = 1) }
        }
    }
}

/** The picture of a card, as wide as it is given room for: what is chosen, pressed, and held for its menu. [over]: drawn on it too. */
@Composable
fun CardPicture(item: Item, server: Server, shape: CardShape, onFocus: () -> Unit = {}, badge: String? = null,
                over: @Composable BoxScope.() -> Unit = {}, onClick: () -> Unit) {
    val form = LocalFormFactor.current
    Box(Modifier.fillMaxWidth().aspectRatio(shape.ratio).then(if (form.isTv) Modifier else Modifier.pressScale())
        .focusCard({ onFocus(); QuestGround.point(item) }, onClick, onMenu = LocalCardMenu.current?.let { menu -> { menu(item) } })
        .background(Palette.surface)) {
        Cover(cardPicture(item, server, shape, form), item.name, Modifier.matchParentSize(), hidden = shape == CardShape.Wide && Prefs.of(LocalContext.current).hides(item))
        over()
        CardMarks(item, badge)
    }
}

private fun cardWidth(shape: CardShape, form: FormFactor): Int = if (shape == CardShape.Poster) form.posterWidth else form.wideWidth

/** Where a card's picture comes from. Whatever fetches it ahead must ask for the same, or it is fetched twice. */
fun cardPicture(item: Item, server: Server, shape: CardShape, form: FormFactor): String? = imageFor(item, server, shape, cardWidth(shape, form) * 2)

/** A library or a genre, pictured by one of its titles, its name across it. */
@Composable
fun PictureCard(name: String, picture: Item?, server: Server, modifier: Modifier, onClick: () -> Unit) {
    val tv = LocalFormFactor.current.isTv
    Box(modifier.aspectRatio(CardShape.Wide.ratio).then(if (tv) Modifier else Modifier.pressScale()).focusCard({}, onClick)
        .background(Palette.surfaceRaised), contentAlignment = Alignment.Center) {
        picture?.let { Cover(cardPicture(it, server, CardShape.Wide, LocalFormFactor.current), null, Modifier.matchParentSize()) }
        Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.45f)))
        Text(name, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(12.dp),
            style = TextStyle(fontSize = if (tv) 22.sp else 18.sp, fontWeight = FontWeight.Bold, color = Color.White, shadow = Shadow(Color.Black, blurRadius = 8f)))
    }
}

/**
 * A title's picture anywhere but on its own page. In the private room it is blurred, where Settings asks for that. [hidden]:
 * blurred anywhere. [large]: as wide as the page, so it takes more to hide it.
 */
@Composable
fun Cover(picture: Any?, name: String?, modifier: Modifier, hidden: Boolean = false, large: Boolean = false, onNone: () -> Unit = {}) {
    val held = hidden || RoomTheme.blursCovers
    // Blur is drawn only from Android 12. Before that, a veil.
    val veiled = held && Build.VERSION.SDK_INT < 31
    Box(modifier) {
        AsyncImage(picture, name, Modifier.matchParentSize().then(if (held) Modifier.blur(if (large) 60.dp else 18.dp) else Modifier),
            contentScale = ContentScale.Crop, onError = { onNone() })
        if (veiled) Box(Modifier.matchParentSize().background(Palette.surface.copy(alpha = 0.92f)))
    }
}

/** What a card says of its title over the picture: [tag] and a mark still to reach the Mac, whether it is watched, how far it has got. */
@Composable
fun BoxScope.CardMarks(item: Item, tag: String? = null) {
    val ledger = LocalLedger.current
    val version = ledger?.version?.intValue
    // A mark just made shows before the Mac has heard of it, and while it is away.
    val now = remember(item, version) { ledger?.apply(item) ?: item }
    Column(Modifier.align(Alignment.TopStart).padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // On the Quest 180°, 360° and 3D titles always say so.
        (tag ?: if (Flavor.quest) ImmersiveTag.of(item.name) else null)?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = Color.White, modifier = Modifier
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(4.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        PendingMark(item.id)
    }
    WatchedMark(now, Modifier.align(Alignment.TopEnd))
    // In the one corner nothing else uses, as on the Mac.
    item.incomplete?.let { said ->
        Icon(Icons.Default.Warning, said, Modifier.align(Alignment.BottomStart).padding(6.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp)).padding(4.dp).size(14.dp),
            tint = Color.White)
    }
    now.progress?.let { WatchedBar(it, Modifier.align(Alignment.BottomStart).fillMaxWidth()) }
}

/** How much of a title has been watched. */
@Composable
fun WatchedBar(watched: Float, modifier: Modifier, colour: Color = Palette.accent, track: Color = Color.Black.copy(alpha = 0.5f)) {
    Box(modifier.height(4.dp).background(track)) {
        Box(Modifier.fillMaxWidth(watched).height(4.dp).background(colour, RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)))
    }
}

/** An accent tick on a finished film, episode or show; on a show under way, how many episodes are left to watch. */
@Composable
fun WatchedMark(item: Item, modifier: Modifier = Modifier) {
    val left = item.unplayedCount ?: 0
    if (item.played) Mark(Symbols.check, modifier.padding(6.dp).background(Palette.accent, RoundedCornerShape(50)).padding(4.dp), 12.dp, tint = Palette.onAccent)
    else if (item.isSeries && left > 0) Text("$left", color = Color.White, style = MaterialTheme.typography.labelMedium,
        modifier = modifier.padding(6.dp).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(horizontal = 7.dp))
}

/** The picture a card shows: an episode's own still, else its show's art. */
fun imageFor(item: Item, server: Server, shape: CardShape, width: Int): String? = when {
    shape == CardShape.Poster && item.isEpisode && item.seriesId != null ->
        server.imageUrl(item.seriesId, "Primary", item.seriesPrimaryTag, width)
    shape == CardShape.Poster -> item.primaryTag?.let { server.imageUrl(item.id, "Primary", it, width) }
    item.isEpisode || item.type == "Video" -> item.primaryTag?.let { server.imageUrl(item.id, "Primary", it, width) }
        ?: item.parentBackdropId?.let { server.imageUrl(it, "Backdrop", item.parentBackdropTag, width) }
    else -> item.backdropTag?.let { server.imageUrl(item.id, "Backdrop", it, width) }
        ?: item.thumbTag?.let { server.imageUrl(item.id, "Thumb", it, width) }
        ?: item.primaryTag?.let { server.imageUrl(item.id, "Primary", it, width) }
}
