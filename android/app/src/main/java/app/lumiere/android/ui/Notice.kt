package app.lumiere.android.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.PriorityHigh
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.lumiere.android.Flavor

/**
 * A few words at the edge of the screen, gone after a few seconds, that never take the remote. Any thread may post one.
 * During a film on the Quest the theater's bar shows it instead of [Host].
 */
object Notice {
    /** [undo] takes back what was just done, for as long as the notice shows. */
    class Shown(val title: String, val detail: String?, val icon: ImageVector?, val tint: Color, val undo: (() -> Unit)?)

    /** How long what was just done can be taken back. */
    const val UNDO_MS = 5_000L

    var current by mutableStateOf<Shown?>(null)
        private set

    fun show(title: String, detail: String? = null, icon: ImageVector? = null, tint: Color = Tint.green, undo: (() -> Unit)? = null) {
        val now = Shown(title, detail, icon, tint, undo)
        // It goes by itself, whatever shows it.
        Handler(Looper.getMainLooper()).apply {
            post { current = now }
            postDelayed({ if (current === now) current = null }, if (undo == null) 3_500L else UNDO_MS)
        }
    }

    /** What went wrong, marked as such: a tick beside "Couldn't reach the Mac" reads as done. */
    fun failed(words: String) = show(words, icon = Icons.Default.PriorityHigh, tint = Tint.orange)

    fun clear() { current = null }

    fun takeBack() {
        val undo = current?.undo
        current = null
        undo?.invoke()
    }

    @Composable
    fun Host() {
        val tv = LocalFormFactor.current.isTv
        var last by remember { mutableStateOf<Shown?>(null) }
        current?.let { last = it }
        Box(Modifier.fillMaxSize(), contentAlignment = if (tv) Alignment.TopEnd else Alignment.TopCenter) {
            AnimatedVisibility(current != null,
                enter = fadeIn() + if (tv) slideInHorizontally { it } else slideInVertically { -it },
                exit = fadeOut() + if (tv) slideOutHorizontally { it } else slideOutVertically { -it }) {
                last?.let { if (tv) OnTv(it) else OnPhone(it) }
            }
        }
    }
}

/** On a TV its undo is the remote's Menu; the Quest has no such key, so there the notice itself is pressed. */
@Composable
private fun OnTv(n: Notice.Shown) {
    val detail = n.detail ?: n.undo?.let { if (Flavor.quest) "Press here to undo" else "Menu to undo" }
    Row(Modifier.padding(top = 28.dp, end = 32.dp).background(Palette.surface, RoundedCornerShape(30.dp)).border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(30.dp))
        .then(if (Flavor.quest && n.undo != null) Modifier.clickable { Notice.takeBack() } else Modifier)
        .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        n.icon?.let {
            Box(Modifier.size(36.dp).background(n.tint, CircleShape), contentAlignment = Alignment.Center) {
                Icon(it, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        Column {
            Text(n.title, style = MaterialTheme.typography.titleSmall, color = Palette.textPrimary)
            detail?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = Palette.textSecondary) }
        }
    }
}

@Composable
private fun OnPhone(n: Notice.Shown) {
    Row(Modifier.statusBarsPadding().padding(top = 8.dp).clip(RoundedCornerShape(50)).background(Palette.surfaceRaised)
        .padding(start = 16.dp, end = if (n.undo != null) 6.dp else 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(n.icon ?: Icons.Default.CheckCircle, null, tint = if (n.icon == null) Palette.accent else n.tint, modifier = Modifier.size(18.dp))
        Column {
            Text(n.title, style = IosType.headline, color = Color.White)
            n.detail?.let { Text(it, style = IosType.footnote, color = Color.White.copy(alpha = 0.7f)) }
        }
        if (n.undo != null) Text("Undo", style = IosType.headline, color = Palette.accent,
            modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Notice.takeBack() }.padding(horizontal = 10.dp, vertical = 4.dp))
    }
}
