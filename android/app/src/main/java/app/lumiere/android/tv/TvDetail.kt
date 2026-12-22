@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.lumiere.android.tv

import app.lumiere.android.api.nextInCollection
import app.lumiere.android.ui.pointable
import app.lumiere.android.ui.hoverFocuses

import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import app.lumiere.android.ui.frosted
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import app.lumiere.android.cache.childrenOrSaved
import app.lumiere.android.cache.episodesOrSaved
import app.lumiere.android.cache.itemOrSaved
import app.lumiere.android.cache.seasonsOrSaved

import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.RemoveDone
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.TICKS_PER_SECOND
import app.lumiere.android.api.extras
import app.lumiere.android.api.personImage
import app.lumiere.android.api.setFavorite
import app.lumiere.android.api.similar
import app.lumiere.android.api.watchOrder
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.LButton
import app.lumiere.android.ui.LChip
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.imageFor
import coil.compose.AsyncImage
import kotlinx.coroutines.launch

/**
 * A title on the TV, in the spotlight's style: the backdrop fills the screen,
 * the logo, facts and story sit low on the left, and Play or Resume has focus
 * on arrival. Below: seasons as tabs and episodes as stills with progress,
 * then the cast, Extras and More Like This.
 */
@Composable
fun TvDetailScreen(state: AppState, id: String, refreshKey: Int, startSeason: String? = null) {
    val server = state.server ?: return
    val userId = state.session?.userId ?: return
    val scope = rememberCoroutineScope()
    var item by remember { mutableStateOf<Item?>(null) }
    var seasons by remember { mutableStateOf<List<Item>>(emptyList()) }
    var season by remember { mutableStateOf<Item?>(null) }
    var episodes by remember { mutableStateOf<List<Item>>(emptyList()) }
    var children by remember { mutableStateOf<List<Item>>(emptyList()) }
    var similar by remember { mutableStateOf<List<Item>>(emptyList()) }
    var extras by remember { mutableStateOf<List<Item>>(emptyList()) }
    var nextUp by remember { mutableStateOf<Item?>(null) }
    var missing by remember { mutableStateOf(false) }
    var nextIn by remember { mutableStateOf<app.lumiere.android.api.NextIn?>(null) }
    /** The language list open over the page: "Audio" or "Subtitle", with the tracks it lists. */
    var langPick by remember { mutableStateOf<Pair<String, List<app.lumiere.android.api.MediaStream>>?>(null) }
    var langVersion by remember { mutableStateOf(0) }

    LaunchedEffect(id, refreshKey) {
        val found = runCatching { state.itemOrSaved(id) }.getOrElse { missing = true; null } ?: return@LaunchedEffect
        missing = false
        item = found
        if (found.isSeries) {
            // Specials always last, so a show never opens on them; newest first when asked for this show.
            seasons = runCatching { state.seasonsOrSaved(id) }.getOrDefault(emptyList()).sortedWith(compareBy { (it.indexNumber ?: 0) == 0 || it.name.contains("Special", true) })
                .let { all -> if (state.settings.seasonsNewestFirst(id)) all.filter { (it.indexNumber ?: 0) != 0 }.reversed() + all.filter { (it.indexNumber ?: 0) == 0 } else all }
            season = season?.let { s -> seasons.firstOrNull { it.id == s.id } }
                ?: startSeason?.let { s -> seasons.firstOrNull { it.id == s } }
                ?: seasons.firstOrNull { (it.unplayedCount ?: 0) > 0 } ?: seasons.firstOrNull()
            nextUp = runCatching { server.nextUp(userId).firstOrNull { it.seriesId == id } }.getOrNull()
        } else if (found.isFolder) children = runCatching { state.childrenOrSaved(id) }.getOrDefault(emptyList())
            // A collection plays in the watch order arranged on the Mac, where there is one.
            .let { c -> if (found.type == "BoxSet") app.lumiere.android.api.inWatchOrder(c, server.watchOrder(id)) else c }
        similar = state.visible(runCatching { server.similar(userId, id) }.getOrDefault(emptyList()))
        extras = server.extras(userId, id)
        // "Next in Monogatari": what follows this in its franchise, never a title the room hides.
        nextIn = server.nextInCollection(userId, found)?.takeIf { !state.hides(it.item.libraryId) }
    }
    LaunchedEffect(season?.id, refreshKey) {
        val s = season ?: return@LaunchedEffect
        episodes = runCatching { state.episodesOrSaved(id, s.id) }.getOrDefault(emptyList())
    }

    // A title the Mac no longer has, or can't reach: said plainly, with a way on.
    if (item == null && missing) return MissingTitle(state)
    val current = item ?: return Box(Modifier.fillMaxSize().background(Palette.ground))
    val list = rememberLazyListState()
    var topFocused by remember { mutableStateOf(true) }
    val topFirst = remember { FocusRequester() }
    val scope2 = rememberCoroutineScope()
    var below by remember { mutableStateOf(0) }
    var section by remember { mutableStateOf(0) }
    var onlyUnwatched by remember { mutableStateOf(false) }
    var refocusEpisodes by remember { mutableStateOf(false) }
    var focusedEp by remember { mutableStateOf<Item?>(null) }
    var epShown by remember { mutableStateOf<Item?>(null) }
    LaunchedEffect(focusedEp) { kotlinx.coroutines.delay(300); epShown = focusedEp }
    val episodesFocus = remember { FocusRequester() }
    LaunchedEffect(topFocused) { if (topFocused) list.animateScrollToItem(0) }

    BoxWithConstraints(Modifier.fillMaxSize().background(Palette.ground)) {
        // Google TV's page: the picture at the top right, fading into the grey on its left
        // and lower edges; the words on plain ground, the rows rising over its foot.
        // On the Quest's colour ground the picture is a framed card at the right, as on Home,
        // and the ground takes on the title's colour (QuestBackdrop).
        if (app.lumiere.android.Flavor.quest && !state.settings.questArtBackdrop) {
            LaunchedEffect(current.id) { app.lumiere.android.ui.ArtColour.of(server, current)?.let { app.lumiere.android.ui.QuestGround.tint = app.lumiere.android.ui.QuestGround.glowOf(it) } }
            app.lumiere.android.ui.HeroArt(current, server, Modifier.align(Alignment.TopEnd).padding(end = 56.dp, top = 48.dp).fillMaxWidth(0.46f))
        } else Box(Modifier.align(Alignment.TopEnd).fillMaxWidth(0.9f).fillMaxHeight(0.92f)) {
            AsyncImage(imageFor(current, server, CardShape.Wide, 1920), null, contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Palette.canvas, 0.25f to Palette.canvas.copy(alpha = 0.5f), 0.5f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Palette.canvas)))
        }
        val h = maxHeight
        // Up from the first row returns to the buttons, which the tall top has
        // scrolled out of the list's reach.
        // The page moves only when what is chosen is off screen: moving along
        // the episodes no longer nudges the whole page each time.
        // The focus line (TvScroll): rows land at one height either way; the top holds still while chosen.
        // The page steers its own scroll, as Home does: nothing moves it but this. The top
        // shows whole while chosen; any other row settles just under the screen's top edge,
        // and moving along a row never moves the page.
        val still = app.lumiere.android.ui.rememberSteeredPageScroll()
        // In the episodes, the top tells about the chosen one (Home's information area), and
        // the row settles just under it.
        val density = androidx.compose.ui.platform.LocalDensity.current
        LaunchedEffect(below, topFocused) {
            if (topFocused) { list.animateScrollToItem(0); return@LaunchedEffect }
            val line = with(density) { (h * if (below == 2) app.lumiere.android.ui.TvSpace.landing else 0.08f).toPx() }
            val info = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == below } ?: return@LaunchedEffect
            list.animateScrollBy(info.offset - line)
        }
        @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides still) {
        LazyColumn(Modifier.onPreviewKeyEvent { e ->
            if (e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_DPAD_UP &&
                e.nativeKeyEvent.action == android.view.KeyEvent.ACTION_DOWN && !topFocused && below == 1) {
                scope2.launch { list.animateScrollToItem(0); kotlinx.coroutines.delay(80); runCatching { topFirst.requestFocus() } }
                true
            } else false
        }, state = list, contentPadding = PaddingValues(bottom = 60.dp + app.lumiere.android.ui.TvSpace.foot)) {
            item {
                Top(state, current, nextUp, Modifier.height(h * app.lumiere.android.ui.TvSpace.banner).onFocusChanged { topFocused = it.hasFocus }, topFirst,
                    inOrder = if (current.type == "BoxSet") children.filter { it.isPlayable }.let { c -> c.firstOrNull { !it.played } ?: c.firstOrNull() } else null,
                    // The star turns only once the Mac has it: offline, the press used to crash the app.
                    onFavourite = { fav -> scope.launch { if (runCatching { server.setFavorite(current.id, fav) }.isSuccess) item = current.copy(favorite = fav) } },
                    onPlayed = { p -> scope.launch { state.ledger.setPlayed(server, current.id, p); item = current.copy(played = p) } })
            }
            // The languages it will play in, as the Mac's chips: the film's own tracks, or the next episode's.
            val tracks = (if (current.isSeries) nextUp ?: episodes.firstOrNull() else current)?.streams.orEmpty()
            if (Languages.unique(tracks, "Audio").isNotEmpty()) item(key = "languages") {
                val chosen = state.settings.tracksFor(Languages.key(current)).also { @Suppress("UNUSED_EXPRESSION") langVersion }
                LanguageChips(Languages.audioLabel(chosen?.first, tracks), Languages.subtitleLabel(chosen?.second),
                    Modifier.padding(start = 56.dp, top = 2.dp, bottom = 6.dp).onFocusChanged { if (it.hasFocus) below = 1 },
                    onAudio = { langPick = "Audio" to tracks }, onSubtitles = { langPick = "Subtitle" to tracks })
            }
            nextIn?.let { n -> item(key = "nextIn") {
                NextInCard(n, server, Modifier.padding(start = 56.dp, top = 4.dp, bottom = 8.dp).onFocusChanged { if (it.hasFocus) below = 1 }) {
                    state.push(Screen.Detail(n.item.id)) }
            } }
            if (seasons.isNotEmpty()) {
                item {
                    // Seasons and their filters in one frosted capsule, as the Library's segmented control.
                    Box(Modifier.padding(start = 56.dp, end = 56.dp, top = 8.dp, bottom = 4.dp)) {
                    LazyRow(Modifier.onFocusChanged { if (it.hasFocus) below = 1 }.focusRestorer()
                        .clip(RoundedCornerShape(50)).background(Palette.surface.copy(alpha = 0.72f)).padding(5.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(seasons, key = { it.id }) { s ->
                            // "Season 2 · 6 of 10": how far through each one is, at a glance.
                            val total = s.childCount; val left = s.unplayedCount
                            // How far through it, as a thin line under the name — Apple's way, no numbers.
                            val done = if (total != null && total > 0 && left != null) (total - left).toFloat() / total else null
                            app.lumiere.android.ui.TvPill({ season = s }, selected = s.id == season?.id) {
                                androidx.compose.foundation.layout.Column {
                                    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) { Text(s.name); if (done == 1f) app.lumiere.android.ui.Mark(app.lumiere.android.ui.Symbols.check, Modifier.padding(start = 6.dp), 14.dp) }
                                    if (done != null && done > 0f && done < 1f) Box(Modifier.padding(top = 3.dp).width(56.dp).height(2.dp)
                                        .background(androidx.compose.material3.LocalContentColor.current.copy(alpha = 0.25f))) {
                                        Box(Modifier.fillMaxWidth(done).height(2.dp).background(androidx.compose.material3.LocalContentColor.current))
                                    }
                                }
                            }
                        }
                        // Watched or not, one pill each: the episode row filtered, and the season marked.
                        if (seasons.size > 2) item(key = "order") {
                            app.lumiere.android.ui.TvPill({
                                state.settings.setSeasonsNewestFirst(id, !state.settings.seasonsNewestFirst(id)); seasons = seasons.filter { (it.indexNumber ?: 0) != 0 }.reversed() + seasons.filter { (it.indexNumber ?: 0) == 0 }
                            }, selected = state.settings.seasonsNewestFirst(id)) { Text("Newest First") }
                        }
                        item(key = "unwatched") { app.lumiere.android.ui.TvPill({ onlyUnwatched = !onlyUnwatched }, selected = onlyUnwatched) { Text("Unwatched") } }
                        item(key = "markseason") {
                            app.lumiere.android.ui.TvPill({
                                val all = episodes; val toPlayed = all.any { !it.played }
                                scope.launch {
                                    all.forEach { e -> runCatching { state.ledger.setPlayed(server, e.id, toPlayed) } }
                                    episodes = all.map { it.copy(played = toPlayed, positionTicks = 0) }
                                    state.homeRefresh++
                                }
                            }) { Text(if (episodes.isNotEmpty() && episodes.all { it.played }) "Mark Season Unwatched" else "Mark Season Watched") }
                        }
                    }
                    }
                }
                item {
                    // Back on a show, the row opens where it was left.
                    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
                    LaunchedEffect(episodes) {
                        val at = episodes.indexOfFirst { it.id == state.lastEpisode[id] }
                        if (at > 0) rowState.scrollToItem(at)
                    }
                    // A long season: pills to jump along it ten at a time.
                    val shownEps = episodes.filter { !onlyUnwatched || !it.played }
                    if (shownEps.size > 20) LazyRow(contentPadding = PaddingValues(horizontal = 56.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items((shownEps.indices step 10).toList()) { from ->
                            app.lumiere.android.ui.TvPill({ scope.launch { rowState.scrollToItem(from) } }) {
                                Text("${shownEps[from].indexNumber ?: from + 1}–${shownEps[minOf(from + 9, shownEps.lastIndex)].indexNumber ?: minOf(from + 10, shownEps.size)}")
                            }
                        }
                    }
                    // A new season loaded under the remote: back onto its first episode, rather
                    // than losing the remote and falling to the top of the page.
                    LaunchedEffect(episodes) {
                        if (refocusEpisodes && episodes.isNotEmpty()) { kotlinx.coroutines.delay(80); runCatching { episodesFocus.requestFocus() }; refocusEpisodes = false }
                    }
                    LazyRow(Modifier.focusRequester(episodesFocus).onFocusChanged { if (it.hasFocus) below = 2 }
                        // Past either end of a season: the next or previous one, as tvOS turns them.
                        .onPreviewKeyEvent { ev ->
                            val k = ev.nativeKeyEvent
                            if (k.action != android.view.KeyEvent.ACTION_DOWN || episodes.isEmpty()) return@onPreviewKeyEvent false
                            val at = seasons.indexOfFirst { it.id == season?.id }
                            val onId = state.lastEpisode[id]
                            when {
                                k.keyCode == android.view.KeyEvent.KEYCODE_DPAD_RIGHT && onId == episodes.last().id && at in 0 until seasons.lastIndex -> {
                                    season = seasons[at + 1]; state.lastEpisode.remove(id); refocusEpisodes = true; true }
                                k.keyCode == android.view.KeyEvent.KEYCODE_DPAD_LEFT && onId == episodes.first().id && at > 0 -> {
                                    season = seasons[at - 1]; state.lastEpisode.remove(id); refocusEpisodes = true; true }
                                else -> false
                            }
                        }
                        .focusRestorer().focusProperties {
                        @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
                        exit = { d -> if (d == androidx.compose.ui.focus.FocusDirection.Left || d == androidx.compose.ui.focus.FocusDirection.Right)
                            androidx.compose.ui.focus.FocusRequester.Cancel else androidx.compose.ui.focus.FocusRequester.Default }
                    }, state = rowState, contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        // The season's own cover leads its episodes, as on the Mac — where it has one that isn't
                        // just the show's. Drawn with the first episode, so the row's places stay the episodes'.
                        val shown = episodes.filter { !onlyUnwatched || !it.played }
                        val cover = season?.let { SeasonCover.of(it, current) }
                        items(shown, key = { it.id }) { e ->
                            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                                if (cover != null && e.id == shown.first().id) AsyncImage(server.imageUrl(cover.first, "Primary", cover.second, 240), season?.name,
                                    contentScale = ContentScale.Crop, modifier = Modifier.height(135.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Palette.surface))
                                Box(Modifier.onFocusChanged { if (it.hasFocus) { state.lastEpisode[id] = e.id; focusedEp = e } }) { Episode(e, state, next = e.id == nextUp?.id) }
                            }
                        }
                    }
                }
            }
            // Each later row: 1 when it is the first below the top (a film has no seasons).
            var next = if (seasons.isNotEmpty()) 3 else 1
            if (children.isNotEmpty()) { val n = next++; item(key = "contents") { Box(Modifier.onFocusChanged { if (it.hasFocus) below = n }) { Row("Contents", children, state) } } }
            // Cast, extras and similar titles behind one row of pills, as the
            // Apple TV app switches them — a shorter page, one section at a time.
            val sections = listOfNotNull<Pair<String, @Composable () -> Unit>>(
                if (current.people.isNotEmpty()) "Cast & Crew" to { Cast(current, state) } else null,
                if (extras.isNotEmpty()) "Extras" to { Row("Extras", extras, state, play = true) } else null,
                if (similar.isNotEmpty()) "More Like This" to { Row("More Like This", similar, state) } else null,
                "Information" to { Information(current) },
            )
            if (sections.isNotEmpty()) {
                val tabsAt = next++
                val blockAt = next++
                item(key = "tabs") {
                    LazyRow(Modifier.padding(top = 18.dp).onFocusChanged { if (it.hasFocus) below = tabsAt }.focusRestorer(),
                        contentPadding = PaddingValues(horizontal = 50.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(sections.size) { i ->
                            app.lumiere.android.ui.TvPill({ section = i }, Modifier.onFocusChanged { if (it.isFocused) section = i },
                                selected = section == i) { Text(sections[i].first) }
                        }
                    }
                }
                item(key = "section") {
                    Box(Modifier.onFocusChanged { if (it.hasFocus) below = blockAt }) { sections.getOrNull(section)?.second?.invoke() }
                }
            }
        }
        }
        // The chosen episode, told about at the top while the remote is in the episodes.
        androidx.compose.animation.AnimatedVisibility(below == 2 && !topFocused && epShown != null,
            enter = androidx.compose.animation.fadeIn(), exit = androidx.compose.animation.fadeOut()) {
            epShown?.let { ep ->
                val hidden = state.settings.hidesSpoilers && !ep.played && ep.positionTicks == 0L
                app.lumiere.android.ui.InfoArea(if (hidden) ep.copy(overview = null) else ep, server, Modifier.fillMaxWidth().height(h * app.lumiere.android.ui.TvSpace.strip))
            }
        }
        langPick?.let { (type, tracks) ->
            val key = Languages.key(current)
            val codes = Languages.unique(tracks, type)
            val chosen = state.settings.tracksFor(key)?.let { if (type == "Audio") it.first else it.second }
            TvChooser(if (type == "Audio") "Audio" else "Subtitles", codes.map(Languages::name),
                chosen?.takeIf { it != "off" }?.let(Languages::name), allLabel = if (type == "Audio") null else "Off",
                onPick = { picked ->
                    val code = codes.firstOrNull { Languages.name(it) == picked }
                    if (type == "Audio") code?.let { state.settings.rememberTracks(key, audio = it) }
                    else state.settings.rememberTracks(key, text = code ?: "off")
                    langVersion++
                }) { langPick = null }
        }
    }
}

@Composable
private fun Top(state: AppState, item: Item, nextUp: Item?, modifier: Modifier, first: FocusRequester, inOrder: Item? = null,
                onFavourite: (Boolean) -> Unit, onPlayed: (Boolean) -> Unit) {
    val server = state.server ?: return
    LaunchedEffect(item.id) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
    Box(modifier.fillMaxWidth()) {
        Column(Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 24.dp).widthIn(max = 440.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // An episode carries its show's logo above its own name, as Apple's episode pages do.
            if (item.isEpisode && item.seriesId != null && item.seriesLogoTag != null)
                AsyncImage(server.imageUrl(item.seriesId, "Logo", item.seriesLogoTag, 500), item.seriesName, contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart, modifier = Modifier.height(48.dp).widthIn(max = 240.dp))
            else item.seriesName?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Palette.accent) }
            if (item.logoTag != null && !item.isEpisode) {
                AsyncImage(server.imageUrl(item.id, "Logo", item.logoTag, 760), item.name, contentScale = ContentScale.Fit,
                    alignment = Alignment.BottomStart, modifier = Modifier.height(72.dp).widthIn(max = 300.dp))
            } else {
                Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(fontSize = 34.sp, lineHeight = 38.sp,
                    fontWeight = FontWeight.SemiBold, color = Color.White, shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 12f)))
            }
            app.lumiere.android.ui.FactPills(listOfNotNull(item.episodeLabel, item.year?.toString()).joinToString("  ·  ").ifEmpty { null },
                item.runtimeTicks?.let { val m = it / TICKS_PER_SECOND / 60; if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m" },
                item.officialRating, listOfNotNull(item.genres.take(3).joinToString(", ").ifEmpty { null },
                    item.communityRating?.let { "★ %.1f".format(it) }))
            // tvOS's summary: when it runs long, it can be chosen, says MORE, and opens in full.
            item.overview?.let { story ->
                var cut by remember(item.id) { mutableStateOf(false) }
                var on by remember { mutableStateOf(false) }
                var open by remember { mutableStateOf(false) }
                Box(Modifier.onFocusChanged { on = it.isFocused }
                    .then(if (cut) Modifier.clickable { open = true } else Modifier)
                    .background(if (on) Color.White.copy(alpha = 0.12f) else Color.Transparent, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)) {
                    Text(story, maxLines = 2, overflow = TextOverflow.Ellipsis, onTextLayout = { cut = it.hasVisualOverflow },
                        style = app.lumiere.android.ui.TvType.body)
                    if (cut) Text("MORE", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White, modifier = Modifier.align(Alignment.BottomEnd)
                            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp))
                }
                if (open) StorySheet(item) { open = false }
            }
            val target = if (item.isSeries) nextUp else item
            // A collection: its titles in release order, the first not yet watched.
            if (inOrder != null) {
                val first = inOrder
                app.lumiere.android.ui.TvPill({ state.push(Screen.Player(first.id, null)) }, selected = true) {
                    app.lumiere.android.ui.Mark(app.lumiere.android.ui.Symbols.play); androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp)); Text("Play in Order · ${first.name}")
                }
            }
            // Play takes the show's own colour, lifted toward the accent so it reads as the button.
            val context = androidx.compose.ui.platform.LocalContext.current
            val showTint by androidx.compose.runtime.produceState<Color?>(null, item.id) {
                value = app.lumiere.android.ui.Ambient.average(context, app.lumiere.android.ui.imageFor(item, server, app.lumiere.android.ui.CardShape.Wide, 64))
                    ?.let { androidx.compose.ui.graphics.lerp(it, Palette.accent, 0.45f) }
            }
            // An unwatched show says where it begins, as Apple's "Start Watching" does.
            if (item.isSeries && target != null && target.positionTicks == 0L && target.indexNumber == 1 && (target.parentIndexNumber ?: 1) <= 1 && !target.played)
                Text("Start with ${target.episodeLabel ?: "the first episode"}" + (target.runtimeTicks?.let { " · ${it / TICKS_PER_SECOND / 60} min" } ?: ""),
                    style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.8f))
            // The first seconds fetched ahead while the page is read, so Play starts sooner.
            LaunchedEffect(target?.id) {
                val t = target ?: return@LaunchedEffect
                kotlinx.coroutines.delay(1500)
                state.session?.userId?.let { u -> app.lumiere.android.player.Playback.warm(server, u, t) }
            }
            // The show's languages as last chosen, as a pill: Back to default with OK.
            if (item.isSeries) state.settings.tracksFor(item.id)?.let { (a, t) ->
                fun lang(c: String?) = c?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifEmpty { it } }
                val label = listOfNotNull(lang(a), when (t) { null -> null; "off" -> "No subtitles"; else -> "${lang(t)} subtitles" })
                    .joinToString(" · ")
                if (label.isNotEmpty()) Text(label, style = MaterialTheme.typography.labelLarge, color = Palette.textSecondary,
                    modifier = Modifier.background(Color.White.copy(alpha = 0.12f), androidx.compose.foundation.shape.RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp))
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    val target = if (item.isSeries) nextUp else item
                    // Nearly over: starting again is likelier than the last minutes.
                    val nearEnd = !item.isSeries && (target?.progress ?: 0f) > 0.9f
                    val resume = target != null && target.positionTicks > 0 && !nearEnd
                    // The white capsule from Home's banner, as the Apple TV app's Play.
                    val playIt = {
                        target?.let { state.push(Screen.Player(it.id, if (nearEnd) 0.0 else it.positionTicks.takeIf { p -> p > 0 }?.let { p -> p / 10_000_000.0 })) } ?: state.push(Screen.Detail(item.id))
                    }
                    androidx.tv.material3.Surface(onClick = playIt, modifier = Modifier.focusRequester(first).pointable(onClick = playIt),
                        shape = androidx.tv.material3.ClickableSurfaceDefaults.shape(RoundedCornerShape(50)),
                        scale = androidx.tv.material3.ClickableSurfaceDefaults.scale(focusedScale = 1.08f),
                        colors = androidx.tv.material3.ClickableSurfaceDefaults.colors(containerColor = Color.White.copy(alpha = 0.92f),
                            contentColor = Color.Black, focusedContainerColor = Color.White, focusedContentColor = Color.Black)) {
                        androidx.compose.foundation.layout.Row(Modifier.height(app.lumiere.android.ui.TvSpace.button).padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            app.lumiere.android.ui.Mark(app.lumiere.android.ui.Symbols.play, tint = Color.Black)
                            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
                            Text(when {
                                target == null -> "Play"
                                nearEnd -> "Start Over"
                                item.isSeries -> (if (resume) "Resume " else "Play ") + (target.episodeLabel ?: "")
                                resume -> "Resume · ${((target.runtimeTicks ?: 0) - target.positionTicks) / TICKS_PER_SECOND / 60} min left"
                                else -> "Play"
                            }, style = app.lumiere.android.ui.TvType.button)
                        }
                    }
                }
                // A finished show: from the beginning again, the history left as it is.
                if (item.isSeries && item.played) item {
                    val scope = androidx.compose.runtime.rememberCoroutineScope()
                    Round(androidx.compose.material.icons.Icons.Default.Replay, "Watch Again") {
                        scope.launch {
                            val uid = state.session?.userId ?: return@launch
                            runCatching { server.episodes(uid, item.id, null) }.getOrNull()?.firstOrNull()
                                ?.let { state.push(Screen.Player(it.id, 0.0)) }
                        }
                    }
                }
                // Round icon buttons beside the big one, named beneath — the Apple TV app's row.
                if (item.isPlayable && item.positionTicks > 0) item {
                    Round(androidx.compose.material.icons.Icons.Default.Replay, "Start Over") { state.push(Screen.Player(item.id, 0.0)) }
                }
                if (item.isPlayable) item {
                    Round(if (item.played) androidx.compose.material.icons.Icons.Default.RemoveDone else androidx.compose.material.icons.Icons.Default.Done,
                        if (item.played) "Unwatched" else "Watched") { onPlayed(!item.played) }
                }
                item {
                    Round(if (item.favorite) androidx.compose.material.icons.Icons.Default.Star else androidx.compose.material.icons.Icons.Default.StarBorder,
                        "Favourite") { onFavourite(!item.favorite) }
                }
                // tvOS's "+": into Up Next before it is started; a tick once it is there.
                if (!state.roomOpen && item.positionTicks == 0L && (item.isPlayable || item.isSeries)) item {
                    val queued = item.id in state.settings.watchlist
                    Round(if (queued) androidx.compose.material.icons.Icons.Default.Check else androidx.compose.material.icons.Icons.Default.Add,
                        if (queued) "In Up Next" else "Up Next") {
                        val w = state.settings.watchlist
                        state.settings.watchlist = if (queued) w - item.id else listOf(item.id) + w
                        state.undo = (if (queued) "Removed from Up Next" else "Added to Up Next") to {
                            state.settings.watchlist = if (queued) listOf(item.id) + state.settings.watchlist else state.settings.watchlist - item.id }
                    }
                }
                item { Round(androidx.compose.material.icons.Icons.Default.MoreHoriz, "More") { state.actionsFor = item } }
            }
        }
    }
}

@Composable
private fun Episode(e: Item, state: AppState, next: Boolean = false) {
    val server = state.server ?: return
    // Apple TV's episode: a wide still, then its number, name, length and a
    // few lines of what happens, so a season reads without opening each one.
    var chosen by remember { mutableStateOf(false) }
    Column(Modifier.width(240.dp).onFocusChanged { chosen = it.hasFocus }) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).focusCard({}, {
            state.push(if (state.settings.episodesOpenPage) Screen.Detail(e.id) else Screen.Player(e.id, null)) }) { state.actionsFor = e }
            // The one to watch next, outlined in the accent so it is found at a glance.
            .then(if (next) Modifier.border(2.dp, Palette.accent.copy(alpha = 0.8f), RoundedCornerShape(10.dp)) else Modifier)
            .background(Palette.surface)) {
            AsyncImage(imageFor(e, server, CardShape.Wide, 560), e.name, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            e.progress?.let { p ->
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.55f))) {
                    Box(Modifier.fillMaxWidth(p).height(4.dp).background(Palette.accent))
                }
            }
            if (e.played) app.lumiere.android.ui.Mark(app.lumiere.android.ui.Symbols.check, Modifier.align(Alignment.TopEnd).padding(6.dp).background(Palette.accent, CircleShape).padding(4.dp),
                12.dp, tint = Palette.onAccent)
            // Selected: a play symbol on a dark disc over the still, as the Apple TV app shows.
            if (chosen) Box(Modifier.align(Alignment.Center).size(46.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center) {
                androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        val hidden = state.settings.hidesSpoilers && !e.played && e.positionTicks == 0L
        // "EPISODE 4 · 24 MIN" in small grey capitals, then the name — the Apple TV app's episode caption.
        Text(listOfNotNull(e.indexNumber?.let { "Episode $it" }, e.runtimeTicks?.let { "${it / TICKS_PER_SECOND / 60} min" },
            e.progress?.let { "${((e.runtimeTicks ?: 0) - e.positionTicks) / TICKS_PER_SECOND / 60} min left" }).joinToString(" · ").uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp, fontWeight = FontWeight.SemiBold), color = Palette.textMuted, maxLines = 1)
        Text(if (hidden) "Episode ${e.indexNumber ?: ""}" else e.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary))
        if (!hidden) e.overview?.let { Text(it, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
            color = Palette.textSecondary, modifier = Modifier.padding(top = 4.dp)) }
    }
}

@Composable
private fun Row(title: String, items: List<Item>, state: AppState, play: Boolean = false) {
    val server = state.server ?: return
    Column(Modifier.padding(top = 16.dp)) {
        Text(title, style = app.lumiere.android.ui.TvType.row,
            modifier = Modifier.padding(start = 56.dp))
        LazyRow(Modifier.focusRestorer(), contentPadding = PaddingValues(horizontal = 56.dp, vertical = 14.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            items(items, key = { it.id }) { it ->
                Column(Modifier.width(if (play) 260.dp else 150.dp)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(if (play) 16f / 9f else 2f / 3f)
                        .focusCard({}, { state.push(if (play) Screen.Player(it.id, 0.0) else Screen.Detail(it.id)) }) { state.actionsFor = it }
                        .background(Palette.surface)) {
                        AsyncImage(imageFor(it, server, if (play) CardShape.Wide else CardShape.Poster, 400), it.name,
                            contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(it.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium.copy(color = Palette.textPrimary))
                }
            }
        }
    }
}

@Composable
private fun Cast(item: Item, state: AppState) {
    val server = state.server ?: return
    Column(Modifier.padding(top = 16.dp)) {
        Text("Cast & Crew", style = app.lumiere.android.ui.TvType.row,
            modifier = Modifier.padding(start = 56.dp))
        LazyRow(Modifier.focusRestorer(), contentPadding = PaddingValues(start = 56.dp, end = 56.dp, top = 14.dp, bottom = 28.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            items(item.people.take(30), key = { it.id + (it.role ?: "") }) { p ->
                // People as Apple shows them on a TV: portrait photos with the
                // poster's own white ring, and the name kept inside the row.
                // Apple's circle: the photo round, ringed in white when chosen. The whole
                // card — photo and names — takes the remote, so scrolling to it brings the
                // names into view too and nothing is cut at the bottom of the page.
                var on by remember { mutableStateOf(false) }
                val lift by androidx.compose.animation.core.animateFloatAsState(if (on) 1.1f else 1f, label = "cast")
                Column(Modifier.width(120.dp).onFocusChanged { on = it.isFocused }
                    .clickable { state.push(Screen.Person(p.id, p.name)) }, horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(104.dp).graphicsLayer { scaleX = lift; scaleY = lift }.clip(CircleShape).background(Palette.surface)
                        .border(3.dp, if (on) Color.White else Color.Transparent, CircleShape), contentAlignment = Alignment.Center) {
                        Text(p.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""))
                        if (p.imageTag != null) AsyncImage(server.personImage(p.id, p.imageTag), p.name, contentScale = ContentScale.Crop,
                            modifier = Modifier.matchParentSize())
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium.copy(
                        color = if (on) Color.White else Palette.textPrimary))
                    Text(p.role?.takeIf { it.isNotBlank() && p.type == "Actor" }?.let { "as $it" } ?: p.role ?: p.type ?: "", maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun Round(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        app.lumiere.android.ui.LIconButton(onClick = onClick, modifier = Modifier.size(app.lumiere.android.ui.TvSpace.button)
            .background(Color.White.copy(alpha = 0.14f), CircleShape)) {
            androidx.compose.material3.Icon(icon, label, tint = app.lumiere.android.ui.pillTint(Color.White))
        }
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * The page's last section, as the Apple TV app ends its: the facts in quiet
 * columns — genres, studio, release, rating, length, and what the file holds.
 */
@Composable
private fun Information(item: Item) {
    val video = item.streams.firstOrNull { it.type == "Video" }
    val audio = item.streams.filter { it.type == "Audio" }
    val subs = item.streams.filter { it.type == "Subtitle" }
    fun lang(c: String?) = c?.let { java.util.Locale.forLanguageTag(it).displayLanguage.ifEmpty { it } }
    val facts = listOfNotNull(
        item.genres.takeIf { it.isNotEmpty() }?.let { "Genres" to it.joinToString(", ") },
        item.studios.takeIf { it.isNotEmpty() }?.let { "Studio" to it.joinToString(", ") },
        item.year?.let { "Released" to "$it" },
        item.officialRating?.let { "Rated" to it },
        item.communityRating?.let { "Rating" to "★ %.1f".format(it) },
        item.runtimeTicks?.let { "Length" to "${it / TICKS_PER_SECOND / 60} min" },
        video?.let { v -> "Video" to listOfNotNull(v.codec?.uppercase(), v.width?.let { w -> "${w}×${v.height}" },
            v.bitDepth?.takeIf { it > 8 }?.let { "$it-bit" }).joinToString(" · ") },
        audio.takeIf { it.isNotEmpty() }?.let { "Audio" to it.mapNotNull { a -> lang(a.language) ?: a.title }.distinct().joinToString(", ") },
        subs.takeIf { it.isNotEmpty() }?.let { "Subtitles" to it.mapNotNull { s -> lang(s.language) ?: s.title }.distinct().joinToString(", ") },
    )
    if (facts.isEmpty()) return
    // The Apple TV app's Information: small grey capitals over white values, in even columns.
    // Selectable as a whole, so Down from its tab brings it onto the screen.
    var on by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 56.dp, end = 56.dp, top = 18.dp, bottom = 28.dp).onFocusChanged { on = it.isFocused }.focusable()
        .background(if (on) Color.White.copy(alpha = 0.05f) else Color.Transparent, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        facts.chunked(3).forEach { row ->
            androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(40.dp)) {
                row.forEach { (k, v) ->
                    Column(Modifier.width(280.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(k.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp,
                            fontWeight = FontWeight.SemiBold), color = Palette.textMuted)
                        Text(v, style = MaterialTheme.typography.bodyMedium, color = Palette.textPrimary, maxLines = 2)
                    }
                }
            }
        }
    }
}

@Composable
private fun MissingTitle(state: AppState) {
    val back = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { back.requestFocus() } }
    Column(Modifier.fillMaxSize().background(Palette.ground).padding(56.dp), verticalArrangement = Arrangement.Center) {
        Text("This title isn't on the Mac any more", style = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.SemiBold, color = Palette.textPrimary))
        Text("It may have been moved or removed, or the Mac may be asleep.", style = MaterialTheme.typography.bodyMedium,
            color = Palette.textSecondary, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp))
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            app.lumiere.android.ui.TvPill({ state.pop() }, Modifier.focusRequester(back), selected = true) { Text("Back") }
            app.lumiere.android.ui.TvPill({ state.tab(Screen.Search) }) { Text("Search for it") }
        }
    }
}

/** The whole summary on a frosted sheet over the page, as tvOS opens MORE; Back closes it. */
@Composable
private fun StorySheet(item: Item, onClose: () -> Unit) {
    androidx.activity.compose.BackHandler(onBack = onClose)
    val hold = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { hold.requestFocus() } }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).focusRequester(hold).focusable()
            .clickable { onClose() }, contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 760.dp).frosted(22).padding(32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (item.isEpisode) "${item.seriesName} · ${item.episodeLabel ?: ""} · ${item.name}" else item.name,
                    style = MaterialTheme.typography.headlineSmall)
                Text(item.overview.orEmpty(), style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 28.sp), color = Palette.textPrimary)
            }
        }
    }
}

/**
 * A season's own cover: its id and tag, when it has a picture that isn't the show's standing in
 * (a season with none inherits the show's, which beside the show's own page says nothing). Pure, so it's tested.
 */
object SeasonCover {
    fun of(season: Item, show: Item): Pair<String, String>? =
        season.primaryTag?.takeIf { it != show.primaryTag }?.let { season.id to it }
}
