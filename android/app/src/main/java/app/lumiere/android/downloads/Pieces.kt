package app.lumiere.android.downloads

import android.os.StatFs
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.lumiere.android.AppState
import app.lumiere.android.Flavor
import app.lumiere.android.ui.CardShape
import app.lumiere.android.ui.Chosen
import app.lumiere.android.ui.Cover
import app.lumiere.android.ui.IosCollapsedTitle
import app.lumiere.android.ui.IosLargeTitle
import app.lumiere.android.ui.LIconButton
import app.lumiere.android.ui.LTextButton
import app.lumiere.android.ui.LocalFormFactor
import app.lumiere.android.ui.Palette
import app.lumiere.android.ui.Symbols
import app.lumiere.android.ui.Tint
import app.lumiere.android.ui.TvSpace
import app.lumiere.android.ui.TvType
import app.lumiere.android.ui.cardPicture
import app.lumiere.android.ui.counted
import app.lumiere.android.ui.focusCard
import app.lumiere.android.ui.pageGround
import app.lumiere.android.ui.sizeInWords
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// What the pages of the downloads are made of, for a finger and for a remote.

@Composable
internal fun DownloadsPage(title: String, trailing: @Composable RowScope.() -> Unit = {}, content: LazyListScope.() -> Unit) {
    val tv = LocalFormFactor.current.isTv
    val side = if (tv) TvSpace.margin else 16.dp
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize().pageGround()) {
        LazyColumn(Modifier.fillMaxSize(), list, PaddingValues(start = side, end = side, top = if (tv) 28.dp else 0.dp, bottom = 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { if (tv) Row(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalAlignment = Alignment.CenterVertically) { Text(title, style = TvType.title); trailing() } else IosLargeTitle(title, 0.dp, trailing) }
            content()
        }
        if (!tv) IosCollapsedTitle(list, title)
    }
}

@Composable
internal fun Heading(words: String) = Text(words, Modifier.padding(top = 18.dp, bottom = 2.dp), style = MaterialTheme.typography.titleLarge)

@Composable
internal fun Said(words: String, modifier: Modifier = Modifier) = Text(words, modifier, style = MaterialTheme.typography.bodyMedium, color = Palette.textSecondary)

/** A show's episodes or a film, taken or left. */
@Composable
internal fun BatchRow(state: AppState, batch: Batch, taken: Boolean, modifier: Modifier = Modifier, toggle: () -> Unit) = Chosen(modifier) { names ->
    Row(Modifier.fillMaxWidth().semantics { toggleableState = ToggleableState(taken) }.focusCard(toggle).background(Palette.surface).padding(end = 14.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        val picture = state.server?.let { cardPicture(batch.items.first(), it, CardShape.Poster, LocalFormFactor.current) }
        Cover(picture, null, Modifier.width(48.dp).aspectRatio(CardShape.Poster.ratio).background(Palette.surfaceRaised))
        Column(Modifier.weight(1f).padding(vertical = 8.dp), Arrangement.spacedBy(2.dp)) {
            Text(if (names) batch.heading else "", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val facts = listOf(batch.which, sizeInWords(batch.bytes)).filter { it.isNotEmpty() }
            Text(facts.joinToString(" · "), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(26.dp).clip(CircleShape).background(if (taken) Palette.accent else Palette.surfaceRaised), Alignment.Center) {
            if (taken) Icon(Symbols.check, null, Modifier.size(16.dp), Palette.onAccent)
        }
    }
}

/** All that is on its way as one, with how long it will take, and each title in it. */
@Composable
internal fun OnItsWayCard(state: AppState, way: OnItsWay) {
    val pace = remember { Pace() }
    var time by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(way) { pace.look(way.come, System.currentTimeMillis()); time = pace.timeFor(way.whole - way.come) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.surface).padding(start = 14.dp, top = 12.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
        if (way.moving.isNotEmpty()) {
            Row(Modifier.padding(end = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Downloading ${counted(way.moving.size, "title")}", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Text("${(way.share * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
            }
            Share(way.share, Modifier.padding(end = 14.dp))
            val said = if (way.isWaiting) way.moving.firstNotNullOfOrNull { it.arrival?.why } else time
            Said(listOfNotNull(said, "${sizeInWords(way.come)} of ${sizeInWords(way.whole)}").joinToString(" · "))
        }
        val shown = (way.failed + way.moving).take(MOST_SHOWN)
        shown.forEach { Coming(state, it) }
        val more = way.these.size - shown.size
        if (more > 0) Said("and $more more")
        Row {
            if (way.failed.isNotEmpty()) LTextButton({ state.tryAgain(way.failed.map { it.download }) }) { Text("Try Again") }
            if (way.these.size > 1) LTextButton({ state.letGo(way.these.map { it.download }) }) { Text("Cancel All") }
        }
    }
}

private const val MOST_SHOWN = 4

@Composable
private fun Coming(state: AppState, one: Here) = Row(verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(listOfNotNull(one.item.heading, one.item.episodeLabel).joinToString(" · "), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        val failed = one.arrival?.stage == Arrival.Stage.Failed
        val coming = one.arrival?.stage == Arrival.Stage.Coming
        Text(if (coming) "${((one.arrival?.share ?: 0f) * 100).toInt()}%" else one.arrival?.why.orEmpty(), style = MaterialTheme.typography.labelMedium, color = if (failed) Palette.danger else Palette.textSecondary)
    }
    LIconButton({ state.letGo(one.download) }) { Icon(Symbols.close, "Cancel ${one.item.heading}", Modifier.size(18.dp)) }
}

@Composable
private fun Share(share: Float, modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Palette.surfaceRaised)) {
    Box(Modifier.fillMaxWidth(share.coerceIn(0f, 1f)).fillMaxHeight().background(Palette.accent))
}

/** The device's storage: Lumiere's part, everything else, and what is free. */
@Composable
internal fun Storage(state: AppState) {
    val cap = state.settings.downloadCapGb
    val count = state.downloads.all.size
    val disk by produceState<LongArray?>(null, count) {
        value = withContext(Dispatchers.IO) { runCatching { StatFs((state.app.getExternalFilesDir(null) ?: state.app.filesDir).path).let { longArrayOf(it.totalBytes, it.availableBytes, state.downloads.usedBytes()) } }.getOrNull() }
    }
    val (total, free, ours) = disk ?: return
    if (total <= 0) return
    fun share(bytes: Long, least: Float) = (bytes.toFloat() / total).coerceAtLeast(least)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Palette.surface).padding(14.dp), Arrangement.spacedBy(10.dp)) {
        Text(if (Flavor.phone) "Phone Storage" else "Storage", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(3.dp)).background(Palette.surfaceRaised)) {
            Box(Modifier.weight(share(ours, 0.006f)).fillMaxHeight().background(Palette.accent))
            Box(Modifier.width(1.dp).fillMaxHeight().background(Palette.surface))
            Box(Modifier.weight(share(total - free - ours, 0.001f)).fillMaxHeight().background(Tint.grey))
            Box(Modifier.weight(share(free, 0.001f)).fillMaxHeight())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Legend(Palette.accent, "Downloads ${sizeInWords(ours)}")
            Legend(Tint.grey, "Other")
            Legend(Palette.surfaceRaised, "Free ${sizeInWords(free)}")
        }
        if (cap > 0) Said("Downloads may use up to $cap GB. Settings can change that.")
    }
}

@Composable
private fun Legend(colour: Color, words: String) = Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
    Box(Modifier.size(9.dp).clip(CircleShape).background(colour))
    Text(words, style = MaterialTheme.typography.labelMedium)
}
