package app.lumiere.android.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.list
import app.lumiere.android.playSeries
import app.lumiere.android.player.Playback
import app.lumiere.android.resume
import app.lumiere.android.ui.FactPills
import app.lumiere.android.ui.NotAllThere
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.PlayCapsule
import app.lumiere.android.ui.RoundButton
import app.lumiere.android.ui.TitleLogo
import app.lumiere.android.ui.TitlePage
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.frosted
import app.lumiere.android.ui.stars
import kotlinx.coroutines.delay

/** What a title is and what can be done with it, low at the left of its page. [play] is the button the remote starts on. */
@Composable
internal fun TitleTop(state: AppState, server: Server, page: TitlePage, item: Item, play: FocusRequester, modifier: Modifier) {
    val next = page.plays
    // The first seconds are fetched while the page is read, so that Play starts sooner.
    LaunchedEffect(next?.id) {
        if (next == null || !next.isPlayable) return@LaunchedEffect
        delay(1_500)
        state.session?.let { Playback.warm(server, it.userId, next) }
    }
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = TvSpace.margin, bottom = 24.dp).widthIn(max = 440.dp), Arrangement.spacedBy(12.dp)) {
            Name(item, server)
            FactPills(listOfNotNull(item.episodeLabel, item.year?.toString()).joinToString("  ·  ").ifEmpty { null }, item.length, item.officialRating,
                listOfNotNull(item.genres.take(3).joinToString(", ").ifEmpty { null }, item.communityRating?.let(::stars)))
            NotAllThere(item)
            item.overview?.let { Story(item, it) }
            Buttons(state, page, item, next, play)
        }
    }
}

/** By its logo. An episode is under its show's, by its own name. */
@Composable
private fun Name(item: Item, server: Server) {
    val name = @Composable {
        Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold,
            color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 12f)))
    }
    if (!item.isEpisode) return TitleLogo(item, server, Modifier.height(72.dp).widthIn(max = 300.dp), 760, name = name)
    TitleLogo(item, server, Modifier.height(48.dp).widthIn(max = 240.dp)) { Text(item.heading, style = MaterialTheme.typography.titleMedium, color = Palette.accent) }
    name()
}

/** Two lines of the story. One that is longer can be chosen, and opens whole. */
@Composable
private fun Story(item: Item, story: String) {
    var cut by remember(story) { mutableStateOf(false) }
    var on by remember { mutableStateOf(false) }
    var open by remember { mutableStateOf(false) }
    // Its words stand in line with the title's; the light behind them reaches out to the left.
    Box(Modifier.offset(x = (-8).dp).onFocusChanged { on = it.isFocused }.then(if (cut) Modifier.clickable(null, null) { open = true } else Modifier)
        .background(if (on) Color.White.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(10.dp)).padding(horizontal = 8.dp, vertical = 4.dp)) {
        Text(story, if (cut) Modifier.makesRoom() else Modifier, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { cut = it.hasVisualOverflow }, style = TvType.body)
        if (cut) Text("MORE", Modifier.align(Alignment.BottomEnd), Color.White, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
    }
    if (open) WholeStory(item, story) { open = false }
}

/** The second of its two lines fades out before its end, for the word that stands there. */
private fun Modifier.makesRoom(): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val from = Offset(size.width - 96.dp.toPx(), size.height / 2)
    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.5f to Color.Black, startX = from.x, endX = size.width), from, blendMode = BlendMode.DstOut)
}

@Composable
private fun WholeStory(item: Item, story: String, close: () -> Unit) {
    val hold = remember { FocusRequester() }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { runCatching { hold.requestFocus() } }
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).focusRequester(hold).clickable(null, null, onClick = close), Alignment.Center) {
            Column(Modifier.widthIn(max = 760.dp).frosted(22).padding(32.dp), Arrangement.spacedBy(12.dp)) {
                Text(listOfNotNull(item.heading, item.episodeLine).joinToString(" · "), style = MaterialTheme.typography.headlineMedium)
                Text(story, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp), color = Palette.textPrimary)
            }
        }
    }
}

@Composable
private fun Buttons(state: AppState, page: TitlePage, item: Item, next: Item?, play: FocusRequester) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlayCapsule(listOfNotNull(page.playWords, item.timeLeft).joinToString(" · "), Modifier.focusRequester(play)) {
            if (next?.isPlayable == true) state.resume(next) else state.playSeries(next ?: item)
        }
        if (item.isPlayable && item.positionTicks > 0) Labelled(Icons.Default.Replay, "Start Over") { state.push(Screen.Player(item.id, 0.0)) }
        if (item.isPlayable) Labelled(if (item.played) Icons.Default.RemoveDone else Icons.Default.Done, if (item.played) "Unwatched" else "Watched") { page.mark(!item.played) }
        Labelled(if (item.favorite) Icons.Default.Star else Icons.Default.StarBorder, "Favourite", page::star)
        // Nothing from the private room goes into Up Next.
        if (!state.roomOpen && item.positionTicks == 0L && (item.isPlayable || item.isSeries)) {
            val listed = item.id in state.settings.watchlist
            Labelled(if (listed) Icons.Default.Check else Icons.Default.Add, if (listed) "In Up Next" else "Up Next") { state.list(item, !listed) }
        }
        Labelled(Icons.Default.MoreHoriz, "More") { state.actionsFor = item }
    }
}

@Composable
private fun Labelled(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        RoundButton(icon, label, onClick = onClick)
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}
