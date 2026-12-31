package app.lumiere.android.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Motion
import app.lumiere.android.R
import app.lumiere.android.Screen
import app.lumiere.android.downloads.Downloads
import app.lumiere.android.downloads.shownDownloads
import app.lumiere.android.tv.OfflineHome
import app.lumiere.android.tv.Wake

/** Home. What it holds is one thing for the phone and the TV; each draws it its own way. */
@Composable
fun HomeScreen(state: AppState) {
    val tv = LocalFormFactor.current.isTv
    val feed = kept("feed") { HomeFeed(state) }
    WhileSeen(feed, state.changes, feed.asks) { feed.load() }
    val titles = feed.titles
    val problem = feed.problem
    Box(Modifier.fillMaxSize().pageGround()) {
        when {
            titles != null -> if (tv) TvHome(state, titles) else PhoneHome(state, feed, titles)
            problem != null -> if (tv) OfflineHome(state, problem, feed::again) else Away(state, problem, Modifier.align(Alignment.Center), feed::again)
            !tv -> Column(Modifier.statusBarsPadding()) { repeat(3) { SkeletonShelf() } }
        }
        if (tv) LaunchIcon(titles == null && problem == null)
        if (titles != null && problem != null) OldNews(state, problem, tv)
    }
}

/** No answer, and no Home saved: what is on the phone plays all the same. */
@Composable
private fun Away(state: AppState, problem: String, modifier: Modifier, again: () -> Unit) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    Unanswered(problem, again = again)
    val here = state.shownDownloads().size
    if (here > 0) LTextButton({ state.push(Screen.Downloads) }) { Text("Watch What's Downloaded ($here)") }
}

/** The app's icon where the launch window had it, fading into Home once there is one. */
@Composable
private fun BoxScope.LaunchIcon(waiting: Boolean) {
    val alpha by animateFloatAsState(if (waiting) 1f else 0f, tween(Motion.ms(450)), label = "icon")
    if (alpha > 0f) Image(painterResource(R.drawable.boot_icon), "Lumiere", Modifier.align(Alignment.Center).size(144.dp).graphicsLayer {
        this.alpha = alpha
        scaleX = 0.92f + 0.08f * alpha
        scaleY = scaleX
    })
}

/** Said over a Home that is older than now, with the reason. A TV wakes the Mac by itself. */
@Composable
private fun BoxScope.OldNews(state: AppState, problem: String, tv: Boolean) {
    if (tv) LaunchedEffect(Unit) { state.settings.wakeAddress.takeIf { it.isNotEmpty() }?.let { Wake.send(it) } }
    Text("$problem This is what was saved.", style = MaterialTheme.typography.labelLarge, color = Palette.textPrimary, textAlign = TextAlign.Center,
        modifier = Modifier.align(Alignment.TopCenter).then(if (tv) Modifier else Modifier.statusBarsPadding().padding(top = 52.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp).background(Palette.surfaceRaised, RoundedCornerShape(50))
            .padding(horizontal = 16.dp, vertical = 8.dp))
}
