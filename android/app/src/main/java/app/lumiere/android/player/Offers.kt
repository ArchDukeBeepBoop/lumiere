package app.lumiere.android.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.Motion
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Segment
import app.lumiere.android.api.clock
import app.lumiere.android.api.similar
import app.lumiere.android.api.tryTo
import app.lumiere.android.local.PhonePicture
import app.lumiere.android.ui.AlertButton
import app.lumiere.android.ui.AlertOver
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.ItemCard
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.WayIn
import app.lumiere.android.ui.entered
import app.lumiere.android.ui.imageFor
import app.lumiere.android.ui.pointerTap
import app.lumiere.android.ui.wayIn
import coil.compose.AsyncImage

/** What is open over the film: one thing at a time. */
internal sealed interface Over {
    /** Has to be answered before anything else goes on, so nothing but the question shows. */
    sealed interface Question : Over

    /** The TV's Info, Chapters and Episodes under the transport, opened on [tab]. */
    data class Tabs(val tab: String = "Info") : Over
    /** The TV's menu above the bar's buttons: "Subtitles", "Audio" or "More". */
    data class Menu(val kind: String) : Over
    /** The phone's one settings sheet: what is heard and read, and how it plays. */
    data object Options : Over
    /** The phone's strip of the season's episodes. */
    data object Episodes : Over
    /** The phone's list of the other devices it can go on on. */
    data object Devices : Over
    /** Started before: on from [at], or from the beginning? */
    data class Resume(val at: Double) : Question
    /** Several episodes have played by themselves. Is anyone there for [next]? */
    data class StillWatching(val next: Item) : Question
    /** A film's end. */
    data object Ended : Question
}

/** Offered over the picture while it lasts. */
internal sealed interface Offer {
    data class Skip(val part: Segment) : Offer
    data class Next(val item: Item) : Offer
    /** The file is long in coming. */
    data object Again : Offer

    val label: String get() = when (this) { is Skip -> part.skipLabel; is Next -> "Next Episode"; Again -> "Try Again" }
    /** What turns it down. */
    val no: String get() = when (this) { is Skip -> "Cancel"; is Next -> "Keep Watching"; Again -> "Keep Waiting" }
}

/** What is offered over the picture. On a TV the remote stays with the player: while [lit], Left and Right choose between its two buttons, and Back turns it down. */
@Composable
internal fun BoxScope.OfferCard(film: Film, lit: Boolean) {
    val offer = film.offer
    // The house lights come up a little for the credits, so that the card can be read; never to black.
    AnimatedVisibility(offer is Offer.Next, Modifier.matchParentSize(), enter = fadeIn(tween(Motion.ms(450))), exit = fadeOut(tween(Motion.ms(300)))) {
        Box(Modifier.fillMaxSize().background(Palette.canvas.copy(alpha = 0.35f)))
    }
    if (offer == null) return
    val counting = film.counting
    // Above the phone's bar, never under it.
    val place = Modifier.align(Alignment.BottomEnd).padding(end = if (film.isTv) 56.dp else 32.dp, bottom = if (film.isTv) 56.dp else 132.dp)
    if (offer is Offer.Next) UpNext(film, offer.item, counting, lit, place)
    else Answers(film, offer, offer.label + (counting?.let { " · $it" } ?: ""), lit, place)
}

/** Yes and no. A phone is asked for no only where it would go on by itself. */
@Composable
private fun Answers(film: Film, offer: Offer, yes: String, lit: Boolean, modifier: Modifier) = Row(modifier, Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
    Answer(film, yes, if (offer is Offer.Skip) Symbols.next else Symbols.play, !film.isTv || lit && !film.refusing, film::take)
    if (film.isTv || offer is Offer.Next || film.counting != null) Answer(film, offer.no, null, film.isTv && lit && film.refusing, film::turnDown)
}

@Composable
private fun Answer(film: Film, label: String, icon: ImageVector?, warm: Boolean, press: () -> Unit) {
    // Lit, it is the one warm light in a dark room. The phone's is always there to press.
    val ink = if (warm) Palette.onAccent else Color.White
    Row((if (film.isTv) Modifier.pointerTap(onClick = press) else Modifier.clickable(onClick = press))
        .background(if (warm) Palette.accent else Palette.overFilm, RoundedCornerShape(12.dp))
        .padding(horizontal = 18.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = ink) }
        Text(label, style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = ink, fontFeatureSettings = "tnum"))
    }
}

/** What comes next, under its picture. A phone on its side is too low for that, so there the picture stands beside it. */
@Composable
private fun UpNext(film: Film, next: Item, counting: Int?, lit: Boolean, modifier: Modifier) {
    val picture = @Composable { size: Modifier ->
        if (!film.state.settings.hides(next)) AsyncImage(if (film.isOwn) PhonePicture(next.id) else imageFor(next, film.server, CardShape.Wide, 640), null, contentScale = ContentScale.Crop,
            modifier = size.aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Palette.surfaceRaised))
    }
    val words = @Composable {
        // Headed as Home heads what comes next.
        Text("NEXT", style = TvType.meta.copy(fontSize = 11.sp, letterSpacing = 1.4.sp, fontWeight = FontWeight.SemiBold, color = Palette.accent))
        Text(film.nameOf(next), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Answers(film, Offer.Next(next), if (counting == null) "Play" else "Play · $counting", lit, Modifier)
    }
    val card = modifier.background(Palette.surface, RoundedCornerShape(14.dp)).padding(12.dp)
    if (standsUpright(LocalConfiguration.current.screenHeightDp)) Column(card.width(324.dp), Arrangement.spacedBy(8.dp)) { picture(Modifier.fillMaxWidth()); words() }
    else Row(card, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        picture(Modifier.width(176.dp))
        Column(Modifier.width(280.dp), Arrangement.spacedBy(8.dp)) { words() }
    }
}

internal fun standsUpright(screenHeight: Int) = screenHeight >= 500

/** "S1 · E4 · Pilot", or without its name where spoilers are hidden. */
private fun Film.nameOf(e: Item): String = state.settings.unspoiled(e).episodeLine ?: e.name

/** The file hasn't come yet, or the Mac has gone. [round]: the phone's Play button is on the screen, and has the ring round it. */
@Composable
internal fun BoxScope.Waiting(film: Film, round: Boolean) {
    if (film.problem != null) return
    if (film.waiting && !round) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    if (film.reconnecting) Text("Reconnecting to the Mac…", Modifier.align(Alignment.TopCenter).padding(top = 36.dp)
        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp), style = TvType.meta)
}

/** What waits for an answer before anything else goes on. */
@Composable
internal fun Questions(film: Film) {
    val item = film.item
    val problem = film.problem
    when (val over = film.over) {
        is Over.Resume -> AlertOver(item?.heading.orEmpty(), item?.episodeLine, listOf(
            AlertButton("Start from Beginning") { film.begin(0.0) }, AlertButton("Resume from ${clock(over.at)}") { film.begin(null) }))
        // Over black: the last picture had shrunk into its corner, and draws no more.
        is Over.StillWatching -> AlertOver("Still watching?", "Next: ${film.nameOf(over.next)}", listOf(
            AlertButton("Stop") { film.leave() }, AlertButton("Keep Watching") { film.open(over.next.id, 0.0) }), dim = 1f)
        Over.Ended -> AlertOver(item?.name.orEmpty(), null, listOf(
            AlertButton("Watch Again") { film.watchAgain() }, AlertButton("Done") { film.leave() }), dim = 0.75f, below = item?.takeUnless { Theater.enabled }?.let { { MoreLike(film, it) } })
        else -> if (problem != null) AlertOver(item?.name ?: "This title can't be played", problem, listOf(
            AlertButton("Try Again") { film.again() }, AlertButton("Back") { film.leave() }))
    }
}

/** More Like This, at a film's end on a TV. Its place is kept while the Mac is asked, so that the question above doesn't jump. */
@Composable
private fun MoreLike(film: Film, item: Item) {
    val state = film.state
    val like by produceState(emptyList<Item>(), item.id) {
        value = state.visible(tryTo { film.server.similar(state.session?.userId.orEmpty(), item.id) }.getOrDefault(emptyList())).take(6)
    }
    val first = remember { WayIn() }
    Column(Modifier.height(268.dp).padding(start = 56.dp)) {
        if (like.isEmpty()) return@Column
        Text("More Like This", style = TvType.row)
        Row(Modifier.padding(top = 8.dp).entered(first).focusGroup(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            like.forEachIndexed { i, other ->
                Box(Modifier.width(96.dp).then(if (i == 0) Modifier.wayIn(first) else Modifier)) {
                    ItemCard(other, film.server, CardShape.Poster, fill = true) { state.replace(Screen.Detail(other.id)) }
                }
            }
        }
    }
}
