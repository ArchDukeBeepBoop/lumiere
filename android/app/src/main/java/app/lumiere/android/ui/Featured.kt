package app.lumiere.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.lumiere.android.AppState
import app.lumiere.android.Motion
import app.lumiere.android.api.Item
import app.lumiere.android.api.Server
import app.lumiere.android.detailOf
import app.lumiere.android.list
import app.lumiere.android.playSeries
import app.lumiere.android.resume
import kotlinx.coroutines.delay

/** The phone's spotlight: new titles to swipe through, which also turn by themselves. A tap on the picture opens the title. */
@Composable
internal fun Featured(state: AppState, server: Server, titles: List<Item>, height: Dp) {
    val pager = rememberPagerState { titles.size }
    val dragged by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(titles.size, dragged) {
        while (!dragged && !Motion.reduced && titles.size > 1) { delay(8_000); pager.animateScrollToPage((pager.currentPage + 1) % titles.size) }
    }
    val near = drift(1f, 1.07f, 16_000)
    Box(Modifier.fillMaxWidth().height(height)) {
        HorizontalPager(pager, Modifier.matchParentSize(), key = { titles[it].id }) { at ->
            // Clipped, or the picture would drift onto the next page.
            Box(Modifier.fillMaxSize().clipToBounds().clickable(remember { MutableInteractionSource() }, null) { state.push(detailOf(titles[at])) }) {
                Cover(imageFor(titles[at], server, CardShape.Wide, 1920), null, Modifier.matchParentSize().graphicsLayer { scaleX = near.value; scaleY = near.value }, large = true)
                // Dark under the status bar, then clear, then into the page's own ground.
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.18f to Color.Transparent,
                    0.45f to Color.Transparent, 0.82f to Palette.canvas.copy(alpha = 0.85f), 1f to Palette.canvas)))
            }
        }
        val at = pager.currentPage.coerceIn(titles.indices)
        Words(state, server, titles[at], Modifier.align(Alignment.BottomCenter)) { PageDots(titles.size, at, Modifier.padding(top = 2.dp)) }
    }
}

@Composable
private fun Words(state: AppState, server: Server, title: Item, modifier: Modifier, foot: @Composable () -> Unit) {
    Column(modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp), Arrangement.spacedBy(10.dp), Alignment.CenterHorizontally) {
        TitleLogo(title, server, Modifier.height(84.dp).fillMaxWidth(0.72f), 700, Alignment.Center) {
            Text(title.heading, style = IosType.largeTitle.copy(fontSize = 30.sp), color = Color.White, maxLines = 2, textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis)
        }
        IosCaption(whatItIs(title), color = Color.White.copy(alpha = 0.75f))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            val listed = title.id in state.settings.watchlist
            if (!state.roomOpen) IosCircle(if (listed) Icons.Default.Check else Icons.Default.Add, if (listed) "Remove from Up Next" else "Add to Up Next", { state.list(title, !listed) })
            IosButton(playWords(title), { if (title.isSeries) state.playSeries(title) else state.resume(title) }, Modifier.width(170.dp), Icons.Default.PlayArrow)
            IosCircle(Icons.Outlined.Info, "Details", { state.push(detailOf(title)) })
        }
        foot()
    }
}
