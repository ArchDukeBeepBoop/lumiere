package app.lumiere.android.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Motion
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.music.Lyrics
import app.lumiere.android.music.Music
import app.lumiere.android.music.OnTheDeck
import app.lumiere.android.music.cover
import app.lumiere.android.music.coverColour
import app.lumiere.android.music.lyricsOf
import app.lumiere.android.music.toneOf
import coil.compose.AsyncImage
import kotlinx.coroutines.delay

/** When a key was last pressed or the screen touched, and what the screensaver has up. */
object Idle {
    var last by mutableLongStateOf(System.currentTimeMillis())
    /** The film left partway, which the screensaver offers back. */
    var leftOff: Item? = null
    /** What OK opens, or with [resumes] goes on with. */
    var showing: Item? = null
    var resumes = false

    fun poke() { last = System.currentTimeMillis() }
}

/** After some still minutes on a page, the library's pictures one after another: a projector should not hold one page for hours. Any key ends it. */
@Composable
fun Screensaver(state: AppState, pool: List<Item>) {
    val minutes = state.settings.screensaverMinutes
    if (minutes <= 0) return
    var due by remember { mutableStateOf(false) }
    LaunchedEffect(Idle.last, minutes) { due = false; delay(minutes * 60_000L - (System.currentTimeMillis() - Idle.last)); due = true }
    if (!due) return
    // Nobody is watching, so the private room shuts.
    LaunchedEffect(Unit) { if (state.roomOpen) { state.closeRoom(); state.tab(Screen.Home) } }
    val song = Music.current?.takeIf { Music.isPlaying }
    if (song != null) SongSaver(state, song) else Pictures(state, pool)
}

/** How far to either side a picture moves, as a part of its width. */
private const val ACROSS = 0.03f

@Composable
private fun Pictures(state: AppState, pool: List<Item>) {
    val server = state.server ?: return
    val left = Idle.leftOff?.takeIf { !state.hides(it.libraryId) && state.ledger.holdsPlaceOf(it) }
    val titles = remember(pool, left) { listOfNotNull(left) + state.visible(pool).filter { it.backdropTag != null && it.id != left?.id }.shuffled() }
    if (titles.isEmpty()) return
    var at by remember(titles) { mutableIntStateOf(0) }
    LaunchedEffect(titles) { while (true) { delay(12_000); at = (at + 1) % titles.size } }
    DisposableEffect(titles, at) {
        Idle.showing = titles[at]
        Idle.resumes = titles[at] === left
        onDispose { Idle.showing = null }
    }
    // Never moved further than it is enlarged, or black shows at its edge.
    val near = drift(1f + 2 * ACROSS, 1.15f, 12_000, Motion.reduced)
    val across = drift(-ACROSS, ACROSS, 24_000, Motion.reduced)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Crossfade(titles[at], animationSpec = tween(1_500), label = "picture") { title ->
            Box(Modifier.fillMaxSize()) {
                AsyncImage(imageFor(title, server, CardShape.Wide, 1280), null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = near.value; scaleY = near.value; translationX = size.width * across.value })
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.8f))))
                Words(title, resumes = title === left)
            }
        }
        if (state.settings.showsClock) TimeNow(Modifier.align(Alignment.TopEnd).padding(36.dp))
    }
}

@Composable
private fun BoxScope.Words(title: Item, resumes: Boolean) {
    Column(Modifier.align(Alignment.BottomStart).padding(48.dp)) {
        Text(title.heading, style = MaterialTheme.typography.headlineLarge, color = Color.White.copy(alpha = 0.85f))
        (title.episodeLine ?: title.year?.toString())?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.6f)) }
        Text(if (resumes) "Press OK to resume" else "Press OK to watch", style = MaterialTheme.typography.labelLarge, color = Color.White,
            modifier = Modifier.padding(top = 14.dp).background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 8.dp))
    }
}

/**
 * Music playing: its record, then the time, the song and the line being sung, to be read from across the room. Each has a place
 * of its own size: placed by what they held, the cover moved with the length of every line.
 */
@Composable
private fun SongSaver(state: AppState, song: Item) {
    LaunchedEffect(Unit) { Idle.showing = null }
    val lyrics = lyricsOf(song, state.server) as? Lyrics.Lines
    val colour = coverColour(song, state.server)
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).background(toneOf(colour)), Alignment.Center) {
        val side = minOf(maxHeight * 0.54f, maxWidth * 0.31f)
        Row(Modifier.fillMaxWidth().padding(horizontal = 64.dp), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
            OnTheDeck(song, state.server, side, colour)
            Column(Modifier.weight(1f).height(side)) {
                TimeNow()
                Text(song.name, style = MaterialTheme.typography.headlineMedium, color = Color.White, modifier = Modifier.padding(top = 10.dp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(song.artistLine, style = MaterialTheme.typography.titleMedium, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                val sung = lyrics?.sung?.let { lyrics.lines.getOrNull(it)?.text }.orEmpty()
                Crossfade(sung, Modifier.weight(1f).fillMaxWidth().padding(top = 20.dp), label = "sung") { line ->
                    Text(line, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 36.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
