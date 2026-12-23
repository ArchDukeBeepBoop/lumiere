package app.lumiere.android.ui

import android.app.Activity
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.SettingsRemote
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.Prefs
import app.lumiere.android.Screen
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.playing
import app.lumiere.android.remote.RemoteClient
import app.lumiere.android.toggleRoom

private val ROWS = listOf("continue", "nextup", "libraries", "recent", "topfilms", "topseries", "topanime", "genres", "watched")

/** What the phone makes of Home. In Up Next a title under way plays at once. Any other opens its page. */
private fun plan(state: AppState) = HomePlan(ROWS, state.settings.phoneUpNextMerged,
    play = { if (it.positionTicks > 0) playing(it) else Screen.Detail(it.id) }, open = { Screen.Detail(it.id) })

/** Home on a phone: the spotlight under the status bar, and the rows. A bar settles over the top as the page moves, and a pull down asks the Mac again. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PhoneHome(state: AppState, feed: HomeFeed, asked: HomeTitles) {
    val server = state.server ?: return
    val page = homePage(state, asked) { plan(state) }
    val list = rememberLazyListState()
    val hero = heroHeight(0.84f)
    Box(Modifier.fillMaxSize().background(Palette.canvas)) {
        PullToRefreshBox(feed.asking, feed::again) {
            LazyColumn(state = list, contentPadding = PaddingValues(bottom = 32.dp)) {
                item("spotlight") { if (page.spotlight.isEmpty()) Spacer(Modifier.height(120.dp)) else Featured(state, server, page.spotlight, hero) }
                items(page.rows, key = { it.key }) { row -> PhoneRow(row.title, onMore = row.more?.let { { state.push(it) } }) { cards(state, server, row) } }
            }
        }
        HomeBar(state, list, hero)
        if (state.roomOpen) Text("Private Room", style = IosType.caption, color = Palette.accent,
            modifier = Modifier.align(Alignment.TopStart).statusBarsPadding().padding(start = 18.dp, top = 18.dp))
    }
}

private fun LazyListScope.cards(state: AppState, server: Server, row: HomeRow) = itemsIndexed(row.cards, key = { _, card -> card.key }) { i, card ->
    val open = { state.push(card.to()) }
    val item = card.item
    when {
        item == null -> PictureCard(card.name, card.picture, server, Modifier.width(200.dp), onClick = open)
        row.look == HomeRow.Look.UpNext -> UpNextCard(item, server, item.id in state.settings.watchlist, open)
        row.look == HomeRow.Look.Ranked -> RankedPoster(item, server, i + 1, open)
        row.look == HomeRow.Look.Poster && card.caption != null -> ItemCard(item, server, CardShape.Poster, line = card.caption, onClick = open)
        else -> ItemCard(item, server, if (row.look == HomeRow.Look.Poster) CardShape.Poster else CardShape.Wide, onClick = open)
    }
}

/** The bar over the top of Home. It comes as the spotlight goes, and until then only its buttons show, over the picture. */
@Composable
private fun HomeBar(state: AppState, list: LazyListState, hero: Dp) {
    val context = LocalContext.current
    val shown by barShown(list, hero)
    val lastTv = remember { RemoteClient.lastTv(context) }
    IosTopBar(shown, "Home", trailing = {
        val over = Modifier.background(Color.Black.copy(alpha = 0.35f * (1f - shown)), CircleShape)
        if (Flavor.isRemote && (lastTv != null || RemoteClient.found.isNotEmpty()))
            IosCircle(Icons.Default.SettingsRemote, "Remote for the TV", { state.push(Screen.Remote) }, over, 34)
        if (state.privateLibraries.isNotEmpty())
            IosCircle(if (state.roomOpen) Icons.Default.LockOpen else Icons.Default.Lock, if (state.roomOpen) "Leave the private room" else "Private room",
                { (context as? Activity)?.let(state::toggleRoom) }, over, 34, if (state.roomOpen) Palette.accent else Color.White)
        IosAvatar(state.session?.userName.orEmpty()) { state.guarded { state.push(Screen.Settings) } }
    })
}

/** A row under its title. With [onMore] the title opens the whole of it. */
@Composable
internal fun PhoneRow(title: String, onMore: (() -> Unit)? = null, content: LazyListScope.() -> Unit) {
    Column(Modifier.padding(top = 18.dp)) {
        IosSectionHeader(title, onMore)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

/** A still with a slim bar for how far it has got, and under it how it goes on, the title and the episode. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpNextCard(item: Item, server: Server, listed: Boolean, onClick: () -> Unit) {
    val menu = LocalCardMenu.current
    Column(Modifier.width(272.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(CardShape.Wide.ratio).pressScale().clip(RoundedCornerShape(10.dp))
            .combinedClickable(remember { MutableInteractionSource() }, null, onLongClick = { menu?.invoke(item) }, onClick = onClick).background(Palette.surface)) {
            Cover(imageFor(item, server, CardShape.Wide, 640), item.heading, Modifier.matchParentSize(), hidden = Prefs.of(LocalContext.current).hides(item))
            item.progress?.let {
                WatchedBar(it, Modifier.align(Alignment.BottomStart).padding(10.dp).fillMaxWidth(0.42f).clip(RoundedCornerShape(50)), Color.White, Color.White.copy(alpha = 0.35f))
            }
        }
        IosCaption(howItGoesOn(item, listed), Modifier.padding(top = 8.dp))
        Text(item.heading, style = IosType.headline, color = Palette.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.episodeLine?.let { Text(it, style = IosType.footnote, color = Palette.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

/** [listed]: put into Up Next by hand. */
internal fun howItGoesOn(item: Item, listed: Boolean): String = when {
    item.positionTicks > 0 -> listOfNotNull("Resume", item.timeLeft).joinToString(" · ")
    listed -> "Up Next"
    item.isEpisode && item.indexNumber != 1 -> "Next Episode"
    else -> "Start Watching"
}

/** A poster with its number in a Top 10 beside it. */
@Composable
private fun RankedPoster(item: Item, server: Server, rank: Int, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text("$rank", Modifier.padding(end = 2.dp),
            style = TextStyle(fontSize = 72.sp, lineHeight = 72.sp, fontWeight = FontWeight.Black, color = Palette.textPrimary.copy(alpha = 0.2f)))
        Column(Modifier.width(LocalFormFactor.current.posterWidth.dp)) {
            CardPicture(item, server, CardShape.Poster, onClick = onClick)
            Text(item.heading, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
